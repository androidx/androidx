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

package androidx.compose.ui.graphics.layer.backdrop

import android.graphics.Canvas as NativeCanvas
import android.os.Build
import android.view.View
import android.view.View.OnAttachStateChangeListener
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi

/**
 * Tracks window draw passes on [ownerView] to distinguish the window's own hardware draw pass from
 * nested or off-screen draws into untracked display lists.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class HostViewDrawPassTracker(
    private val ownerView: View,
    private val isHostActive: () -> Boolean,
    private val onDetached: () -> Unit,
) {
    /**
     * False from activation until a window draw pass starts: layers drawn in an already-running
     * pass were not all observed, so captures wait for the next complete pass.
     */
    var isObservingWindowPass = false
        private set

    /**
     * True once [isObservingWindowPass] has been entered at least once in the current activation
     * epoch. Draws occurring before the first observed pass are pre-isolation and are not tainted
     * as untracked.
     */
    var hasObservedPassInEpoch = false
        private set

    var drawPassCanvas: NativeCanvas? = null
        private set

    private var ignoredDrawPassDepth = 0

    /**
     * Set by [ViewTreeObserver.OnDrawListener] during the window's draw dispatch and consumed by
     * [beginDrawPass], proving the pass targets the window rather than an untracked display list.
     */
    private var isWindowDrawn = false
    private var isClearPosted = false
    private var isAttachListenerInstalled = false
    private var drawObserver: ViewTreeObserver? = null
    private var drawListener: ViewTreeObserver.OnDrawListener? = null
    private var clearWindowDrawn: Runnable? = null
    private var attachListener: OnAttachStateChangeListener? = null
    private var lastDrawPassWidth = 0
    private var lastDrawPassHeight = 0

    val windowWidth: Int
        get() = ownerView.width

    val windowHeight: Int
        get() = ownerView.height

    val isInPass: Boolean
        get() = drawPassCanvas != null

    /** Returns true when [canvas] is the active window draw-pass canvas. */
    fun isPassCanvas(canvas: NativeCanvas): Boolean = canvas === drawPassCanvas

    /** Invalidates [ownerView] to schedule a window draw pass. */
    fun requestDraw() {
        ownerView.invalidate()
    }

    /** Resets pass observation state and installs window attach and draw listeners. */
    fun onActivate() {
        isObservingWindowPass = false
        hasObservedPassInEpoch = false
        installAttachListener()
        installDrawListener()
    }

    /** Clears pass observation state and removes installed window listeners. */
    fun onDeactivate() {
        isObservingWindowPass = false
        hasObservedPassInEpoch = false
        removeDrawListener()
        cancelClearWindowDrawn()
        removeAttachListener()
    }

    /** Resets pass state when [ownerView] detaches from its window and notifies [onDetached]. */
    fun onViewDetachedFromWindow() {
        removeDrawListener()
        cancelClearWindowDrawn()
        isWindowDrawn = false
        isObservingWindowPass = false
        drawPassCanvas = null
        ignoredDrawPassDepth = 0
        onDetached()
    }

    /**
     * Marks the tracker as observing window draw passes and returns true on the first transition.
     */
    fun startObservingWindowPass(): Boolean {
        if (isObservingWindowPass) return false
        isObservingWindowPass = true
        hasObservedPassInEpoch = true
        return true
    }

    /** Stops observing window draw passes until the next pass starts. */
    fun stopObservingWindowPass() {
        isObservingWindowPass = false
    }

    /**
     * Attempts to begin tracking a window draw pass on [canvas]. Returns false when the pass is
     * nested, software-rendered, detached, inside a layer recording, or not announced by the
     * window's draw dispatch.
     */
    fun beginDrawPass(canvas: NativeCanvas, activeRecordingId: Int): Boolean {
        if (
            drawPassCanvas != null ||
                ignoredDrawPassDepth > 0 ||
                !canvas.isHardwareAccelerated ||
                !ownerView.isAttachedToWindow ||
                activeRecordingId != 0 ||
                (isHostActive() && !consumeWindowDrawSignal())
        ) {
            ignoredDrawPassDepth++
            return false
        }
        drawPassCanvas = canvas
        return true
    }

    /** Pops one nested ignored draw pass and returns true if an ignored pass was active. */
    fun popIgnoredDrawPass(): Boolean {
        if (ignoredDrawPassDepth <= 0) return false
        ignoredDrawPassDepth--
        return true
    }

    /** Clears the active window draw-pass canvas. */
    fun endDrawPass() {
        drawPassCanvas = null
    }

    /** Updates recorded window dimensions and returns true if the window size changed. */
    fun checkWindowResized(): Boolean {
        val width = ownerView.width
        val height = ownerView.height
        if (width != lastDrawPassWidth || height != lastDrawPassHeight) {
            lastDrawPassWidth = width
            lastDrawPassHeight = height
            return true
        }
        return false
    }

    private fun installAttachListener() {
        if (isAttachListenerInstalled) return
        val listener =
            attachListener
                ?: object : OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            if (isHostActive()) installDrawListener()
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            this@HostViewDrawPassTracker.onViewDetachedFromWindow()
                        }
                    }
                    .also { attachListener = it }
        ownerView.addOnAttachStateChangeListener(listener)
        isAttachListenerInstalled = true
    }

    private fun removeAttachListener() {
        if (!isAttachListenerInstalled) return
        attachListener?.let { ownerView.removeOnAttachStateChangeListener(it) }
        isAttachListenerInstalled = false
    }

    private fun installDrawListener() {
        val listener =
            drawListener
                ?: ViewTreeObserver.OnDrawListener { onWindowDraw() }.also { drawListener = it }
        val observer = ownerView.viewTreeObserver
        try {
            val old = drawObserver
            if (old != null && old !== observer && old.isAlive) old.removeOnDrawListener(listener)
            observer.removeOnDrawListener(listener)
            observer.addOnDrawListener(listener)
            drawObserver = observer
        } catch (_: IllegalStateException) {
            // Thrown inside the window's draw dispatch; the next draw pass retries.
        }
    }

    private fun removeDrawListener() {
        isWindowDrawn = false
        val listener = drawListener ?: return
        val old = drawObserver
        drawObserver = null
        try {
            if (old != null && old.isAlive) old.removeOnDrawListener(listener)
            val current = ownerView.viewTreeObserver
            if (current !== old && current.isAlive) current.removeOnDrawListener(listener)
        } catch (_: IllegalStateException) {
            // Left in place: inert while inactive, replaced on next activation.
        }
    }

    private fun cancelClearWindowDrawn() {
        if (isClearPosted) {
            clearWindowDrawn?.let { ownerView.handler?.removeCallbacks(it) }
            isClearPosted = false
        }
    }

    private fun onWindowDraw() {
        if (!isHostActive()) return
        isWindowDrawn = true
        if (!isClearPosted) {
            val clear =
                clearWindowDrawn
                    ?: Runnable {
                        isWindowDrawn = false
                        isClearPosted = false
                    }
                        .also { clearWindowDrawn = it }
            isClearPosted = ownerView.handler?.postAtFrontOfQueue(clear) == true
        }
    }

    private fun consumeWindowDrawSignal(): Boolean {
        val observer = drawObserver
        if (observer !== ownerView.viewTreeObserver) {
            // A floating observer merges into the window's on attach, keeping its listener.
            val merged = observer != null && !observer.isAlive
            installDrawListener()
            if (!merged) {
                isWindowDrawn = false
                requestDraw()
                return false
            }
        }
        val drawn = isWindowDrawn
        isWindowDrawn = false
        return drawn
    }
}
