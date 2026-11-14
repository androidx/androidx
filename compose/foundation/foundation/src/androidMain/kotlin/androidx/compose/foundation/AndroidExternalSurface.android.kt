/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.compose.foundation

import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.IBinder
import android.view.Display
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.window.InputTransferToken
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.setFrom
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import java.util.WeakHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * [SurfaceScope] is a scoped environment provided by [AndroidExternalSurface] and
 * [AndroidEmbeddedExternalSurface] to handle [Surface] lifecycle events.
 *
 * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceColors
 */
public interface SurfaceScope {
    /**
     * Invokes [onChanged] when the surface's geometry (width and height) changes. Always invoked on
     * the main thread.
     */
    public fun Surface.onChanged(onChanged: Surface.(width: Int, height: Int) -> Unit)

    /**
     * Invokes [onDestroyed] when the surface is destroyed. All rendering into the surface should
     * stop immediately after [onDestroyed] is invoked. Always invoked on the main thread.
     */
    public fun Surface.onDestroyed(onDestroyed: Surface.() -> Unit)
}

/**
 * [SurfaceCoroutineScope] is a scoped environment provided by [AndroidExternalSurface] and
 * [AndroidEmbeddedExternalSurface] when a new [Surface] is created. This environment is a coroutine
 * scope that also provides access to a [SurfaceScope] environment which can itself be used to
 * handle other [Surface] lifecycle events.
 *
 * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceColors
 * @see SurfaceScope
 * @see AndroidExternalSurfaceScope
 */
public interface SurfaceCoroutineScope : SurfaceScope, CoroutineScope

/**
 * [AndroidExternalSurfaceScope] is a scoped environment provided when an [AndroidExternalSurface]
 * or [AndroidEmbeddedExternalSurface] is first initialized. This environment can be used to
 * register a lambda to invoke when a new [Surface] associated with the
 * [AndroidExternalSurface]/[AndroidEmbeddedExternalSurface] is created.
 */
public interface AndroidExternalSurfaceScope {
    /**
     * Invokes [onSurface] when a new [Surface] is created. The [onSurface] lambda is invoked on the
     * main thread as part of a [SurfaceCoroutineScope] to provide a coroutine context. Always
     * invoked on the main thread.
     *
     * @param onSurface Callback invoked when a new [Surface] is created. The initial dimensions of
     *   the surface are provided.
     */
    public fun onSurface(
        onSurface: suspend SurfaceCoroutineScope.(surface: Surface, width: Int, height: Int) -> Unit
    )
}

/**
 * Configures [Surface] rendering and child [SurfaceControlViewHost.SurfacePackage] hosting for
 * [AndroidExternalSurface].
 *
 * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceChildSurfaceHostSample
 * @see AndroidExternalSurface
 * @see ChildSurfaceHostScope
 */
public sealed interface AndroidExternalSurfaceHostScope : AndroidExternalSurfaceScope {
    /**
     * Invokes [onHost] on the main thread once this [AndroidExternalSurface] is attached to a
     * window with a non-zero size, keeping it active until the surface detaches from the window,
     * resets for reuse, or leaves composition.
     *
     * Unlike [onSurface], [onHost] stays active when the underlying buffer [Surface] is destroyed
     * (such as when the app moves to the background), preserving the attached package until the app
     * returns. When both [onSurface] and `onChildSurfaceHost` are registered, any attached
     * [SurfaceControlViewHost.SurfacePackage] composites above the [onSurface] buffer layer.
     *
     * Returning normally from [onHost] keeps any attached [SurfaceControlViewHost.SurfacePackage]
     * and [ChildSurfaceHostScope.onSizeChanged] callback active until the host ends the session,
     * but immediately executes any `finally` block and completes [ChildSurfaceHostScope]'s
     * [CoroutineScope]. Keep [onHost] suspended (for example, via
     * [kotlinx.coroutines.awaitCancellation]) when releasing resources in `finally` or launching
     * coroutines from [ChildSurfaceHostScope.onSizeChanged].
     *
     * When the host ends the session (on detach, reset, or leaving composition), any attached
     * [SurfaceControlViewHost.SurfacePackage] is cleared and released before [onHost] is cancelled
     * and `finally` blocks run. Release caller-owned resources such as [SurfaceControlViewHost] in
     * `finally`. If [onHost] is cancelled or fails from within, any attached package is cleared and
     * released once [onHost] unwinds.
     *
     * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceChildSurfaceHostSample
     * @param onHost coroutine block run while this surface can host a child surface package
     */
    @RequiresApi(Build.VERSION_CODES.R)
    public fun onChildSurfaceHost(onHost: suspend ChildSurfaceHostScope.() -> Unit)
}

/**
 * Provides host tokens, display metadata, and package attachment inside
 * [AndroidExternalSurfaceHostScope.onChildSurfaceHost].
 *
 * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceChildSurfaceHostSample
 * @see AndroidExternalSurfaceHostScope.onChildSurfaceHost
 */
@RequiresApi(Build.VERSION_CODES.R)
public sealed interface ChildSurfaceHostScope : CoroutineScope {
    /**
     * The host window token of this [AndroidExternalSurface], or `null` if the host window has no
     * input channel.
     *
     * Pass this token to [SurfaceControlViewHost] on API 30–34, or to remote APIs that require an
     * [IBinder] host token. On API 35 and above, prefer [inputTransferToken] when the target API
     * accepts [InputTransferToken].
     */
    public val hostToken: IBinder?

    /**
     * The host [InputTransferToken] of this [AndroidExternalSurface], or `null` if the host window
     * has no input channel.
     *
     * Pass this token to [SurfaceControlViewHost] or
     * [android.view.WindowManager.transferTouchGesture] on API 35 and above.
     */
    @get:RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    public val inputTransferToken: InputTransferToken?

    /** The [Display] hosting this [AndroidExternalSurface]. */
    public val display: Display

    /**
     * The current target pixel size of the child surface.
     *
     * Matches `surfaceSize` when non-[IntSize.Zero], or the layout size of this
     * [AndroidExternalSurface] otherwise. Register [onSizeChanged] to be notified when this size
     * changes.
     */
    public val size: IntSize

    /**
     * Registers a callback invoked on the main thread whenever [size] changes while this host
     * session is active. Calling this again replaces the previously registered callback. Must be
     * called on the main thread (the default dispatcher of
     * [AndroidExternalSurfaceHostScope.onChildSurfaceHost]).
     *
     * @param onSizeChanged callback invoked on the main thread with the new target pixel size
     */
    @MainThread public fun onSizeChanged(onSizeChanged: (size: IntSize) -> Unit)

    /**
     * Shows [surfacePackage] inside this [AndroidExternalSurface], or clears the current package
     * when `null`.
     *
     * This method takes ownership of [surfacePackage] and releases it when replaced, cleared with
     * `null`, or when the host session ends. Do not release [surfacePackage] after passing it here.
     * If called after the host session ends, [surfacePackage] is released immediately and the call
     * is ignored. Must be called on the main thread (the default dispatcher of
     * [AndroidExternalSurfaceHostScope.onChildSurfaceHost]).
     *
     * Touches are delivered directly to the embedded surface when using
     * [AndroidExternalSurfaceZOrder.OnTop]. With [AndroidExternalSurfaceZOrder.Behind] or
     * [AndroidExternalSurfaceZOrder.MediaOverlay], the host window receives touches; on API 35 and
     * above, transfer each gesture individually via
     * [android.view.WindowManager.transferTouchGesture] inside
     * [androidx.compose.ui.input.pointer.pointerInteropFilter] (on
     * [android.view.MotionEvent.ACTION_DOWN]) or [androidx.compose.ui.input.pointer.pointerInput].
     * On API 30–34, embedded surfaces behind the host window cannot receive touch events.
     *
     * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceChildSurfaceHostTouchTransferSample
     * @param surfacePackage child surface package to show, or `null` to clear and release the
     *   current package
     */
    @MainThread
    public fun setChildSurfacePackage(surfacePackage: SurfaceControlViewHost.SurfacePackage?)
}

/**
 * Base class for [AndroidExternalSurface] and [AndroidEmbeddedExternalSurface] state. This class
 * provides methods to properly dispatch lifecycle events on [Surface] creation, change, and
 * destruction. Surface creation is treated as a coroutine launch, using the specified [scope] as
 * the parent. This scope must be the main thread scope.
 */
private abstract class BaseAndroidExternalSurfaceState(val scope: CoroutineScope) :
    AndroidExternalSurfaceScope, SurfaceScope {

    private var onSurface:
        (suspend SurfaceCoroutineScope.(surface: Surface, width: Int, height: Int) -> Unit)? =
        null
    private var onSurfaceChanged: (Surface.(width: Int, height: Int) -> Unit)? = null
    private var onSurfaceDestroyed: (Surface.() -> Unit)? = null

    private var job: Job? = null

    override fun onSurface(
        onSurface: suspend SurfaceCoroutineScope.(surface: Surface, width: Int, height: Int) -> Unit
    ) {
        this.onSurface = onSurface
    }

    override fun Surface.onChanged(onChanged: Surface.(width: Int, height: Int) -> Unit) {
        onSurfaceChanged = onChanged
    }

    override fun Surface.onDestroyed(onDestroyed: Surface.() -> Unit) {
        onSurfaceDestroyed = onDestroyed
    }

    /**
     * Dispatch a surface creation event by launching a new coroutine in [scope]. Any previous job
     * from a previous surface creation dispatch is cancelled.
     */
    fun dispatchSurfaceCreated(surface: Surface, width: Int, height: Int) {
        if (onSurface != null) {
            job =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    job?.cancelAndJoin()
                    val receiver =
                        object :
                            SurfaceCoroutineScope,
                            SurfaceScope by this@BaseAndroidExternalSurfaceState,
                            CoroutineScope by this {}
                    onSurface?.invoke(receiver, surface, width, height)
                }
        }
    }

    /**
     * Dispatch a surface change event, providing the surface's new width and height. Must be
     * invoked from the main thread.
     */
    fun dispatchSurfaceChanged(surface: Surface, width: Int, height: Int) {
        onSurfaceChanged?.invoke(surface, width, height)
    }

    /**
     * Dispatch a surface destruction event. Any pending job from [dispatchSurfaceCreated] is
     * cancelled before dispatching the event. Must be invoked from the main thread.
     */
    fun dispatchSurfaceDestroyed(surface: Surface) {
        onSurfaceDestroyed?.invoke(surface)
        job?.cancel()
    }
}

private class AndroidExternalSurfaceState(scope: CoroutineScope) :
    BaseAndroidExternalSurfaceState(scope),
    AndroidExternalSurfaceHostScope,
    SurfaceHolder.Callback {

    private var lastWidth = -1
    private var lastHeight = -1

    // Stored as Any? so AndroidExternalSurfaceState verifies cleanly on API 24-29 and adds only a
    // single null check when onChildSurfaceHost is unused.
    var childHostController: Any? = null
    var isChildHostBound: Boolean = false
        private set

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onChildSurfaceHost(onHost: suspend ChildSurfaceHostScope.() -> Unit) {
        SurfaceViewPackageApi30.setOnHost(this, scope, onHost)
    }

    fun bindChildHost(
        view: SurfaceView,
        initialSurfaceSize: IntSize,
        previousHostJob: Job? = null,
    ) {
        isChildHostBound = true
        val activeController = childHostController
        if (activeController != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SurfaceViewPackageApi30.bindToView(
                activeController,
                view,
                initialSurfaceSize,
                previousHostJob,
            )
        }
    }

    fun takeChildHostJob(): Job? {
        val controller = childHostController ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SurfaceViewPackageApi30.takeHostJob(controller)
        } else {
            null
        }
    }

    fun unbindChildHost(view: SurfaceView, isRelease: Boolean) {
        val controller = childHostController
        if (controller != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SurfaceViewPackageApi30.unbindFromView(controller, view, isRelease)
        } else if (
            isRelease &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            SurfaceViewPackageApi30.releasePlaceholder(view)
        }
        isChildHostBound = false
    }

    fun updateSurfaceSize(newSurfaceSize: IntSize) {
        val controller = childHostController
        if (controller != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            SurfaceViewPackageApi30.updateSurfaceSize(controller, newSurfaceSize)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val frame = holder.surfaceFrame
        lastWidth = frame.width()
        lastHeight = frame.height()

        dispatchSurfaceCreated(holder.surface, lastWidth, lastHeight)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (lastWidth != width || lastHeight != height) {
            lastWidth = width
            lastHeight = height

            dispatchSurfaceChanged(holder.surface, width, height)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        dispatchSurfaceDestroyed(holder.surface)
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private class ChildSurfaceHostController(private val scope: CoroutineScope) :
    View.OnAttachStateChangeListener, View.OnLayoutChangeListener {

    private var boundView: SurfaceView? = null
    private var requestedSurfaceSize: IntSize = IntSize.Zero
    @Volatile private var currentSizePacked: Long = IntSize.Zero.packedValue
    var currentSize: IntSize
        get() = IntSize(currentSizePacked)
        private set(value) {
            currentSizePacked = value.packedValue
        }

    private var onChildSurfaceHost: (suspend ChildSurfaceHostScope.() -> Unit)? = null
    private var hostJob: Job? = null
    private var activeHostScope: ChildSurfaceHostScopeImpl? = null
    private var childPackage: SurfaceControlViewHost.SurfacePackage? = null

    fun setOnHost(onHost: suspend ChildSurfaceHostScope.() -> Unit) {
        onChildSurfaceHost = onHost
    }

    fun takeHostJob(): Job? = hostJob.also { hostJob = null }

    fun bindToView(
        view: SurfaceView,
        initialSurfaceSize: IntSize,
        previousHostJob: Job? = null,
    ) {
        requestedSurfaceSize = initialSurfaceSize
        if (previousHostJob != null && hostJob == null) {
            hostJob = previousHostJob
        }
        if (onChildSurfaceHost == null) {
            currentSize = IntSize.Zero
            return
        }
        boundView = view
        view.addOnAttachStateChangeListener(this)
        view.addOnLayoutChangeListener(this)
        syncSizeAndMaybeStart()
    }

    fun unbindFromView(view: SurfaceView, isRelease: Boolean) {
        view.removeOnAttachStateChangeListener(this)
        view.removeOnLayoutChangeListener(this)
        val needsPlaceholder = !isRelease && view.isAttachedToWindow
        stopSession(needsPlaceholder = needsPlaceholder)
        if (isRelease) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                SurfaceViewPackageApi30.releasePlaceholder(view)
            }
            onChildSurfaceHost = null
        }
        if (boundView === view) {
            boundView = null
        }
        currentSize = IntSize.Zero
    }

    fun updateSurfaceSize(newSurfaceSize: IntSize) {
        if (requestedSurfaceSize == newSurfaceSize) return
        requestedSurfaceSize = newSurfaceSize
        syncSizeAndMaybeStart()
    }

    override fun onViewAttachedToWindow(v: View) {
        if (boundView !== v) return
        syncSizeAndMaybeStart()
    }

    override fun onViewDetachedFromWindow(v: View) {
        if (boundView !== v) return
        val surfaceView = v as SurfaceView
        stopSession(needsPlaceholder = false)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            SurfaceViewPackageApi30.releasePlaceholder(surfaceView)
        }
    }

    override fun onLayoutChange(
        v: View,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        oldLeft: Int,
        oldTop: Int,
        oldRight: Int,
        oldBottom: Int,
    ) {
        if (boundView !== v) return
        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
            syncSizeAndMaybeStart()
        }
    }

    private fun resolveTargetSize(view: SurfaceView): IntSize {
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return IntSize.Zero
        val requested = requestedSurfaceSize
        return if (requested != IntSize.Zero) requested else IntSize(width, height)
    }

    private fun syncSizeAndMaybeStart() {
        val view = boundView ?: return
        val targetSize = resolveTargetSize(view)
        if (targetSize.width > 0 && targetSize.height > 0) {
            val previousSize = currentSize
            currentSize = targetSize
            val hostScope = activeHostScope
            if (
                hostScope != null &&
                    hostScope.isSessionActive &&
                    hostScope.coroutineContext[Job]?.isCancelled != true &&
                    targetSize != previousSize
            ) {
                hostScope.onSizeChanged?.invoke(targetSize)
            }
        }
        maybeStart()
    }

    private fun maybeStart() {
        val onHost = onChildSurfaceHost ?: return
        if (activeHostScope != null) return
        val view = boundView ?: return
        if (!view.isAttachedToWindow) return
        val targetSize = resolveTargetSize(view)
        if (targetSize.width <= 0 || targetSize.height <= 0) return
        val display = view.display ?: return
        currentSize = targetSize

        val hostToken = SurfaceViewPackageApi30.getHostToken(view)
        val inputTransferToken =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                SurfaceViewPackageApi35.getInputTransferToken(view)
            } else {
                null
            }
        val previousJob = hostJob
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val currentJob = coroutineContext[Job]
            var hostScope: ChildSurfaceHostScopeImpl? = null
            var completedNormally = false
            try {
                coroutineScope {
                    val createdScope =
                        ChildSurfaceHostScopeImpl(
                            controller = this@ChildSurfaceHostController,
                            coroutineScope = this,
                            hostToken = hostToken,
                            _inputTransferToken = inputTransferToken,
                            display = display,
                        )
                    hostScope = createdScope
                    activeHostScope = createdScope
                    previousJob?.cancelAndJoin()
                    if (createdScope.isSessionActive && activeHostScope === createdScope) {
                        hostJob = currentJob
                        createdScope.onHost()
                    }
                }
                completedNormally = true
            } finally {
                val createdScope = hostScope
                if (
                    createdScope != null &&
                        (!completedNormally ||
                            createdScope.coroutineContext[Job]?.isCancelled == true) &&
                        activeHostScope === createdScope &&
                        createdScope.isSessionActive
                ) {
                    deactivateSession(
                        createdScope,
                        needsPlaceholder = boundView?.isAttachedToWindow == true,
                    )
                }
            }
        }
    }

    private fun deactivateSession(
        hostScope: ChildSurfaceHostScopeImpl,
        needsPlaceholder: Boolean,
    ) {
        if (!hostScope.isSessionActive) return
        hostScope.isSessionActive = false
        hostScope.onSizeChanged = null
        val view = boundView
        val pkg = childPackage
        childPackage = null
        if (pkg != null && view != null) {
            SurfaceViewPackageApi30.clearChildSurfacePackage(view, pkg, needsPlaceholder)
        }
    }

    private fun stopSession(needsPlaceholder: Boolean) {
        val hostScope = activeHostScope ?: return
        activeHostScope = null
        deactivateSession(hostScope, needsPlaceholder)
        hostJob?.cancel()
        hostScope.coroutineContext[Job]?.cancel()
    }

    fun setChildSurfacePackage(
        hostScope: ChildSurfaceHostScopeImpl,
        surfacePackage: SurfaceControlViewHost.SurfacePackage?,
    ) {
        val view = boundView
        if (
            !hostScope.isSessionActive ||
                activeHostScope !== hostScope ||
                view == null ||
                (surfacePackage != null && hostScope.coroutineContext[Job]?.isCancelled == true)
        ) {
            surfacePackage?.release()
            return
        }
        val previous = childPackage
        if (previous === surfacePackage) return
        if (surfacePackage != null) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                SurfaceViewPackageApi30.setChildSurfacePackageApi30To32(
                    view,
                    previous,
                    surfacePackage,
                )
            } else {
                view.setChildSurfacePackage(surfacePackage)
                // Release explicitly because SurfaceView skips releasing its previous package when
                // no surface control exists (such as while backgrounded).
                previous?.release()
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    SurfaceViewPackageApi30.releasePlaceholder(view)
                }
            }
            childPackage = surfacePackage
        } else if (previous != null) {
            SurfaceViewPackageApi30.clearChildSurfacePackage(
                view,
                previous,
                needsPlaceholder = view.isAttachedToWindow,
            )
            childPackage = null
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private class ChildSurfaceHostScopeImpl(
    private val controller: ChildSurfaceHostController,
    coroutineScope: CoroutineScope,
    override val hostToken: IBinder?,
    private val _inputTransferToken: Any?,
    override val display: Display,
) : ChildSurfaceHostScope, CoroutineScope by coroutineScope {
    var isSessionActive = true
    var onSizeChanged: ((IntSize) -> Unit)? = null

    @get:RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override val inputTransferToken: InputTransferToken?
        get() = _inputTransferToken as InputTransferToken?

    override val size: IntSize
        get() = controller.currentSize

    override fun onSizeChanged(onSizeChanged: (size: IntSize) -> Unit) {
        if (isSessionActive && coroutineContext[Job]?.isCancelled != true) {
            this.onSizeChanged = onSizeChanged
        }
    }

    override fun setChildSurfacePackage(surfacePackage: SurfaceControlViewHost.SurfacePackage?) {
        controller.setChildSurfacePackage(this, surfacePackage)
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private object SurfaceViewPackageApi30 {
    private class PendingPlaceholder(
        val host: SurfaceControlViewHost,
        val surfacePackage: SurfaceControlViewHost.SurfacePackage,
        val detachListener: View.OnAttachStateChangeListener,
    )

    // Allocated lazily on API 30-33 only when a placeholder package is installed.
    private var placeholders: WeakHashMap<SurfaceView, PendingPlaceholder>? = null

    fun setOnHost(
        state: AndroidExternalSurfaceState,
        scope: CoroutineScope,
        onHost: suspend ChildSurfaceHostScope.() -> Unit,
    ) {
        val controller =
            (state.childHostController as? ChildSurfaceHostController)
                ?: ChildSurfaceHostController(scope).also { state.childHostController = it }
        controller.setOnHost(onHost)
    }

    fun bindToView(
        controller: Any,
        view: SurfaceView,
        initialSurfaceSize: IntSize,
        previousHostJob: Job? = null,
    ) {
        (controller as ChildSurfaceHostController).bindToView(
            view,
            initialSurfaceSize,
            previousHostJob,
        )
    }

    fun takeHostJob(controller: Any): Job? =
        (controller as ChildSurfaceHostController).takeHostJob()

    fun unbindFromView(controller: Any, view: SurfaceView, isRelease: Boolean) {
        (controller as ChildSurfaceHostController).unbindFromView(view, isRelease)
    }

    fun updateSurfaceSize(controller: Any, newSurfaceSize: IntSize) {
        (controller as ChildSurfaceHostController).updateSurfaceSize(newSurfaceSize)
    }

    fun setChildSurfacePackageApi30To32(
        view: SurfaceView,
        previous: SurfaceControlViewHost.SurfacePackage?,
        surfacePackage: SurfaceControlViewHost.SurfacePackage,
    ) {
        // On API 30-32, SurfaceView.setChildSurfacePackage skips reparentSurfacePackage() whenever
        // mSurfacePackage.getSurfaceControl() != null. Clear any installed placeholder first so
        // lastSc becomes null, and when replacing an active package, swap in a temporary
        // placeholder to unparent previous and release it so SurfaceView reparents surfacePackage.
        releasePlaceholder(view)
        if (previous != null) {
            val display = view.display
            if (display != null) {
                val host = SurfaceControlViewHost(view.context, display, getHostToken(view))
                val tempPkg = host.surfacePackage
                if (tempPkg != null) {
                    view.setChildSurfacePackage(tempPkg)
                    tempPkg.release()
                }
                host.release()
            }
            // Release explicitly because SurfaceView skips releasing previous when no surface
            // control exists (such as while backgrounded) or if view.display was null.
            previous.release()
        }
        view.setChildSurfacePackage(surfacePackage)
    }

    fun clearChildSurfacePackage(
        view: SurfaceView,
        pkg: SurfaceControlViewHost.SurfacePackage,
        needsPlaceholder: Boolean,
    ) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA -> {
                SurfaceViewPackageApi36.clearChildSurfacePackage(view, pkg)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                SurfaceViewPackageApi34.clearChildSurfacePackage(pkg)
            }
            else -> {
                // On API 30-33, SurfacePackage.getSurfaceControl() is not public. Swap in a
                // placeholder package while attached to unparent pkg (and on API 30, prevent
                // reparentSurfacePackage from crashing on a released package if the surface
                // recreates).
                if (needsPlaceholder) {
                    installPlaceholder(view)
                } else {
                    releasePlaceholder(view)
                }
                pkg.release()
            }
        }
    }

    private fun installPlaceholder(view: SurfaceView) {
        releasePlaceholder(view)
        val display = view.display ?: return
        val context = view.context
        val host = SurfaceControlViewHost(context, display, getHostToken(view))
        // Do not call host.setView: getSurfacePackage() already returns a valid package wrapping
        // the empty container SurfaceControl without registering a touchable/focusable window.
        val placeholderPkg = host.surfacePackage
        if (placeholderPkg != null) {
            view.setChildSurfacePackage(placeholderPkg)
            trackPlaceholder(view, host, placeholderPkg)
            return
        }
        host.release()
    }

    fun releasePlaceholder(view: SurfaceView) {
        val pending = placeholders?.remove(view) ?: return
        view.removeOnAttachStateChangeListener(pending.detachListener)
        pending.surfacePackage.release()
        pending.host.release()
    }

    private fun trackPlaceholder(
        view: SurfaceView,
        host: SurfaceControlViewHost,
        surfacePackage: SurfaceControlViewHost.SurfacePackage,
    ) {
        val listener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) {
                    releasePlaceholder(v as SurfaceView)
                }
            }
        view.addOnAttachStateChangeListener(listener)
        val map =
            placeholders
                ?: WeakHashMap<SurfaceView, PendingPlaceholder>().also { placeholders = it }
        map[view] = PendingPlaceholder(host, surfacePackage, listener)
    }

    @Suppress("DEPRECATION") fun getHostToken(view: SurfaceView): IBinder? = view.hostToken
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private object SurfaceViewPackageApi34 {
    fun clearChildSurfacePackage(currentPackage: SurfaceControlViewHost.SurfacePackage) {
        // getSurfaceControl() returns null after release despite its @NonNull platform annotation.
        val surfaceControl: SurfaceControl? = currentPackage.surfaceControl
        if (surfaceControl != null && surfaceControl.isValid) {
            SurfaceControl.Transaction().use { it.reparent(surfaceControl, null).apply() }
        }
        currentPackage.release()
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private object SurfaceViewPackageApi35 {
    fun getInputTransferToken(view: SurfaceView): InputTransferToken? =
        try {
            view.rootSurfaceControl?.inputTransferToken
        } catch (_: IllegalStateException) {
            // rootSurfaceControl can throw IllegalStateException if the view root is detaching.
            null
        }
}

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
private object SurfaceViewPackageApi36 {
    fun clearChildSurfacePackage(
        view: SurfaceView,
        currentPackage: SurfaceControlViewHost.SurfacePackage,
    ) {
        // Skip clearing if already released so SurfaceView.clearChildSurfacePackage does not throw;
        // SurfaceView.reparentSurfacePackage ignores a released package if the surface recreates.
        val surfaceControl: SurfaceControl? = currentPackage.surfaceControl
        if (surfaceControl != null && surfaceControl.isValid) {
            view.clearChildSurfacePackage()
        } else {
            currentPackage.release()
        }
    }
}

@Composable
private fun rememberAndroidExternalSurfaceState(): AndroidExternalSurfaceState {
    val scope = rememberCoroutineScope()
    return remember(scope) { AndroidExternalSurfaceState(scope) }
}

/**
 * Defines the z-order of an [AndroidExternalSurface]. When using an [AndroidExternalSurface], a new
 * [Surface] is created and displayed as a separate window layer whose position in the windows layer
 * stack relative to the parent window is decided by its z-order. This class provides constants to
 * set that z-order.
 */
@JvmInline
public value class AndroidExternalSurfaceZOrder private constructor(public val zOrder: Int) {
    public companion object {
        /** The [Surface]'s window layer is positioned behind the parent window. */
        public val Behind: AndroidExternalSurfaceZOrder
            get() = AndroidExternalSurfaceZOrder(0)

        /**
         * The [Surface]'s window layer is positioned behind the parent window but above other
         * [Surface] window layers marked [Behind].
         */
        public val MediaOverlay: AndroidExternalSurfaceZOrder
            get() = AndroidExternalSurfaceZOrder(1)

        /** The [Surface]'s window layer is positioned above the parent window. */
        public val OnTop: AndroidExternalSurfaceZOrder
            get() = AndroidExternalSurfaceZOrder(2)
    }
}

/**
 * Provides a dedicated drawing [Surface] as a separate layer positioned by default behind the
 * window holding the [AndroidExternalSurface] composable. Because [AndroidExternalSurface] uses a
 * separate window layer, graphics composition is handled by the system compositor which can bypass
 * the GPU and provide better performance and power usage characteristics compared to
 * [AndroidEmbeddedExternalSurface]. It is therefore recommended to use [AndroidExternalSurface]
 * over [AndroidEmbeddedExternalSurface] whenever possible.
 *
 * The [Surface] provided can be used to present content that's external to Compose, such as a video
 * stream (from a camera or a media player), OpenGL, Vulkan...The provided [Surface] can be rendered
 * into using a thread different from the main thread.
 *
 * The z-ordering of the surface can be controlled using the [zOrder] parameter:
 * - [AndroidExternalSurfaceZOrder.Behind]: positions the surface behind the window
 * - [AndroidExternalSurfaceZOrder.MediaOverlay]: positions the surface behind the window but above
 *   other [AndroidExternalSurfaceZOrder.Behind] surfaces
 * - [AndroidExternalSurfaceZOrder.OnTop]: positions the surface above the window
 *
 * The drawing surface is opaque by default, which can be controlled with the [isOpaque] parameter.
 * When the surface is transparent, you may need to change the z-order to see something behind the
 * surface.
 *
 * To start rendering, the caller must first acquire the [Surface] when it's created. This is
 * achieved by providing the [onInit] lambda, which allows the caller to register an appropriate
 * [AndroidExternalSurfaceScope.onSurface] callback. The [onInit] lambda can also be used to
 * initialize/cache resources needed once a surface is available.
 *
 * After acquiring a surface, the caller can start rendering into it. Rendering into a surface can
 * be done from any thread.
 *
 * It is recommended to register the [SurfaceScope.onChanged] and [SurfaceScope.onDestroyed]
 * callbacks to properly handle the lifecycle of the surface and react to dimension changes. You
 * must ensure that the rendering thread stops interacting with the surface when the
 * [SurfaceScope.onDestroyed] callback is invoked.
 *
 * If a [surfaceSize] is specified (set to non-[IntSize.Zero]), the surface will use the specified
 * size instead of the layout size of this composable. The surface will be stretched at render time
 * to fit the layout size. This can be used for instance to render at a lower resolution for
 * performance reasons.
 *
 * Register [AndroidExternalSurfaceHostScope.onChildSurfaceHost] in [onInit] and call
 * [ChildSurfaceHostScope.setChildSurfacePackage] to embed [SurfaceControlViewHost] content (such as
 * UI from another process) on Android 11 (API 30) and above. When [surfaceSize] is
 * non-[IntSize.Zero], any attached [SurfaceControlViewHost.SurfacePackage] is also cropped and
 * stretched to match [surfaceSize], and [ChildSurfaceHostScope.size] reports [surfaceSize].
 *
 * @param modifier Modifier to be applied to the [AndroidExternalSurface]
 * @param isOpaque Whether the managed surface should be opaque or transparent.
 * @param surfaceSize Sets the surface size independently of the layout size of this
 *   [AndroidExternalSurface]. If set to [IntSize.Zero], the surface size will be equal to the
 *   [AndroidExternalSurface] layout size.
 * @param zOrder Sets the z-order of the surface relative to its parent window.
 * @param isSecure Control whether the surface view's content should be treated as secure,
 *   preventing it from appearing in screenshots or from being viewed on non-secure displays.
 * @param onInit Lambda invoked on first composition. This lambda can be used to declare
 *   [AndroidExternalSurfaceScope.onSurface] or [AndroidExternalSurfaceHostScope.onChildSurfaceHost]
 *   callbacks.
 * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceColors
 * @sample androidx.compose.foundation.samples.AndroidExternalSurfaceChildSurfaceHostSample
 */
@Composable
public fun AndroidExternalSurface(
    modifier: Modifier = Modifier,
    isOpaque: Boolean = true,
    surfaceSize: IntSize = IntSize.Zero,
    zOrder: AndroidExternalSurfaceZOrder = AndroidExternalSurfaceZOrder.Behind,
    isSecure: Boolean = false,
    onInit: AndroidExternalSurfaceHostScope.() -> Unit,
) {
    val state = rememberAndroidExternalSurfaceState()

    AndroidView(
        factory = { context ->
            object : SurfaceView(context) {
                var attachedState: AndroidExternalSurfaceState? = null
            }
        },
        modifier = modifier,
        onReset = { view -> state.unbindChildHost(view, isRelease = false) },
        onRelease = { view -> state.unbindChildHost(view, isRelease = true) },
        update = { view ->
            var previousHostJob: Job? = null
            if (view.attachedState !== state) {
                view.attachedState?.let {
                    it.unbindChildHost(view, isRelease = false)
                    previousHostJob = it.takeChildHostJob()
                    view.holder.removeCallback(it)
                }
                state.onInit()
                view.holder.addCallback(state)
                view.attachedState = state
            }

            if (surfaceSize != IntSize.Zero) {
                view.holder.setFixedSize(surfaceSize.width, surfaceSize.height)
            } else {
                view.holder.setSizeFromLayout()
            }

            view.holder.setFormat(
                if (isOpaque) {
                    PixelFormat.OPAQUE
                } else {
                    PixelFormat.TRANSLUCENT
                }
            )

            when (zOrder) {
                AndroidExternalSurfaceZOrder.Behind -> view.setZOrderOnTop(false)
                AndroidExternalSurfaceZOrder.MediaOverlay -> view.setZOrderMediaOverlay(true)
                AndroidExternalSurfaceZOrder.OnTop -> view.setZOrderOnTop(true)
            }

            view.setSecure(isSecure)

            Snapshot.withoutReadObservation {
                if (!state.isChildHostBound) {
                    state.bindChildHost(view, surfaceSize, previousHostJob)
                } else {
                    state.updateSurfaceSize(surfaceSize)
                }
            }
        },
    )
}

private class AndroidEmbeddedExternalSurfaceState(scope: CoroutineScope) :
    BaseAndroidExternalSurfaceState(scope), TextureView.SurfaceTextureListener {

    var surfaceSize = IntSize.Zero
    val matrix = android.graphics.Matrix()

    private var surfaceTextureSurface: Surface? = null

    override fun onSurfaceTextureAvailable(
        surfaceTexture: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        var w = width
        var h = height

        if (surfaceSize != IntSize.Zero) {
            w = surfaceSize.width
            h = surfaceSize.height
            surfaceTexture.setDefaultBufferSize(w, h)
        }

        val surface = Surface(surfaceTexture)
        surfaceTextureSurface = surface

        dispatchSurfaceCreated(surface, w, h)
    }

    override fun onSurfaceTextureSizeChanged(
        surfaceTexture: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        var w = width
        var h = height

        if (surfaceSize != IntSize.Zero) {
            w = surfaceSize.width
            h = surfaceSize.height
            surfaceTexture.setDefaultBufferSize(w, h)
        }

        dispatchSurfaceChanged(surfaceTextureSurface!!, w, h)
    }

    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
        dispatchSurfaceDestroyed(surfaceTextureSurface!!)
        surfaceTextureSurface = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        // onSurfaceTextureUpdated is called when the content of the SurfaceTexture
        // has changed, which is not relevant to us since we are the producer here
    }
}

@Composable
private fun rememberAndroidEmbeddedExternalSurfaceState(): AndroidEmbeddedExternalSurfaceState {
    val scope = rememberCoroutineScope()
    return remember { AndroidEmbeddedExternalSurfaceState(scope) }
}

/**
 * Provides a dedicated drawing [Surface] embedded directly in the UI hierarchy. Unlike
 * [AndroidExternalSurface], [AndroidEmbeddedExternalSurface] positions its surface as a regular
 * element inside the composable hierarchy. This means that graphics composition is handled like any
 * other UI widget, using the GPU. This can lead to increased power and memory bandwidth usage
 * compared to [AndroidExternalSurface]. It is therefore recommended to use [AndroidExternalSurface]
 * over [AndroidEmbeddedExternalSurface] whenever possible.
 *
 * [AndroidEmbeddedExternalSurface] can however be useful when interactions with other widgets is
 * necessary, for instance if the surface needs to be "sandwiched" between two other widgets, or if
 * it must participate in visual effects driven by a `Modifier.graphicsLayer{}`.
 *
 * The [Surface] provided can be used to present content that's external to Compose, such as a video
 * stream (from a camera or a media player), OpenGL, Vulkan... The provided [Surface] can be
 * rendered into using a thread different from the main thread.
 *
 * The drawing surface is opaque by default, which can be controlled with the [isOpaque] parameter.
 *
 * To start rendering, the caller must first acquire the [Surface] when it's created. This is
 * achieved by providing the [onInit] lambda, which allows the caller to register an appropriate
 * [AndroidExternalSurfaceScope.onSurface] callback. The [onInit] lambda can also be used to
 * initialize/cache resources needed once a surface is available.
 *
 * After acquiring a surface, the caller can start rendering into it. Rendering into a surface can
 * be done from any thread.
 *
 * It is recommended to register the [SurfaceScope.onChanged] and [SurfaceScope.onDestroyed]
 * callbacks to properly handle the lifecycle of the surface and react to dimension changes. You
 * must ensure that the rendering thread stops interacting with the surface when the
 * [SurfaceScope.onDestroyed] callback is invoked.
 *
 * If a [surfaceSize] is specified (set to non-[IntSize.Zero]), the surface will use the specified
 * size instead of the layout size of this composable. The surface will be stretched at render time
 * to fit the layout size. This can be used for instance to render at a lower resolution for
 * performance reasons.
 *
 * @param modifier Modifier to be applied to the [AndroidExternalSurface]
 * @param isOpaque Whether the managed surface should be opaque or transparent. If transparent, the
 *   surface will be positioned above the parent window.
 * @param surfaceSize Sets the surface size independently of the layout size of this
 *   [AndroidExternalSurface]. If set to [IntSize.Zero], the surface size will be equal to the
 *   [AndroidExternalSurface] layout size.
 * @param transform Sets the transform to apply to the [Surface]. Some transforms might prevent the
 *   content from drawing all the pixels contained within this Composable's bounds. In such
 *   situations, make sure to set [isOpaque] to `false`.
 * @param onInit Lambda invoked on first composition. This lambda can be used to declare a
 *   [AndroidExternalSurfaceScope.onSurface] callback that will be invoked when a surface is
 *   available.
 * @sample androidx.compose.foundation.samples.AndroidEmbeddedExternalSurfaceColors
 */
@Composable
public fun AndroidEmbeddedExternalSurface(
    modifier: Modifier = Modifier,
    isOpaque: Boolean = true,
    surfaceSize: IntSize = IntSize.Zero,
    transform: Matrix? = null,
    onInit: AndroidExternalSurfaceScope.() -> Unit,
) {
    val state = rememberAndroidEmbeddedExternalSurfaceState()

    AndroidView(
        factory = { TextureView(it) },
        modifier = modifier,
        onReset = {},
        update = { view ->
            if (surfaceSize != IntSize.Zero) {
                view.surfaceTexture?.setDefaultBufferSize(surfaceSize.width, surfaceSize.height)
            }
            state.surfaceSize = surfaceSize
            if (view.surfaceTextureListener !== state) {
                state.onInit()
                view.surfaceTextureListener = state
            }
            view.isOpaque = isOpaque
            // If transform is null, we'll call setTransform(null) which sets the
            // identity transform on the TextureView
            view.setTransform(transform?.let { state.matrix.apply { setFrom(transform) } })
        },
    )
}
