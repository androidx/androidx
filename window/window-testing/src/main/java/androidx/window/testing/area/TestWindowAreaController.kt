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

package androidx.window.testing.area

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.View
import android.view.Window
import androidx.annotation.GuardedBy
import androidx.concurrent.AndroidXExecutors
import androidx.core.util.Consumer
import androidx.window.area.WindowArea
import androidx.window.area.WindowArea.Type.Companion.TYPE_REAR_FACING
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_PRESENT_ON_AREA
import androidx.window.area.WindowAreaCapability.Operation.Companion.OPERATION_TRANSFER_TO_AREA
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_ACTIVE
import androidx.window.area.WindowAreaCapability.Status.Companion.WINDOW_AREA_STATUS_AVAILABLE
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import androidx.window.area.WindowAreaToken
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor

/**
 * Test [WindowAreaController] implementation backing [WindowAreaControllerRule].
 *
 * Simulates [WindowArea] availability, device transfer via [transferToWindowArea], and presentation
 * sessions via [presentContentOnWindowArea].
 *
 * @param initialWindowAreas initial [WindowArea] instances reported to [addWindowAreasListener];
 *   each must have a unique [WindowArea.token]
 * @throws IllegalArgumentException if [initialWindowAreas] contains duplicate tokens, or if any
 *   [WindowArea] in [initialWindowAreas] sets [OPERATION_PRESENT_ON_AREA] to
 *   [WINDOW_AREA_STATUS_ACTIVE]
 */
internal class TestWindowAreaController(initialWindowAreas: List<WindowArea> = emptyList()) :
    WindowAreaController() {

    private val lock = Any()

    @GuardedBy("lock")
    private val currentWindowAreaMap = LinkedHashMap<WindowAreaToken, WindowArea>()

    @GuardedBy("lock") private val listeners = mutableListOf<ListenerRegistration>()

    @GuardedBy("lock")
    private val activePresentationSessions =
        mutableMapOf<WindowAreaToken, TestWindowAreaSessionPresenter>()

    init {
        synchronized(lock) {
            requireValidWindowAreasLocked(initialWindowAreas)
            for (windowArea in initialWindowAreas) {
                currentWindowAreaMap[windowArea.token] = windowArea
            }
        }
    }

    /**
     * Current [WindowArea] instances reported by this controller.
     *
     * Use [setWindowAreas] to update this list and notify listeners registered via
     * [addWindowAreasListener].
     */
    internal val windowAreas: List<WindowArea>
        get() = synchronized(lock) { currentWindowAreaMap.values.toList() }

    /**
     * Replaces the [WindowArea] instances reported by this controller.
     *
     * Ends any active presentation sessions from the previous [WindowArea] list whose [WindowArea]
     * is removed or no longer has [WINDOW_AREA_STATUS_ACTIVE] for [OPERATION_PRESENT_ON_AREA], and
     * notifies listeners registered via [addWindowAreasListener]. Each [WindowArea] must have a
     * unique [WindowArea.token].
     *
     * @param windowAreas new [WindowArea] instances to report
     * @throws IllegalArgumentException if [windowAreas] contains duplicate tokens, or if any
     *   [WindowArea] sets [OPERATION_PRESENT_ON_AREA] to [WINDOW_AREA_STATUS_ACTIVE] without an
     *   active presentation session
     */
    internal fun setWindowAreas(windowAreas: List<WindowArea>) {
        val sessionsToClose = mutableListOf<TestWindowAreaSessionPresenter>()
        synchronized(lock) {
            requireValidWindowAreasLocked(windowAreas)
            val updatedWindowAreas = windowAreas.associateBy { it.token }
            // End active sessions from the previous WindowArea collection if their WindowArea was
            // removed or is no longer active for presentation. Snapshot first so the map isn't
            // modified while iterating.
            val sessionsToEnd = activePresentationSessions.filterKeys { token ->
                val updatedArea = updatedWindowAreas[token]
                updatedArea == null ||
                    updatedArea.getCapability(OPERATION_PRESENT_ON_AREA).status !=
                        WINDOW_AREA_STATUS_ACTIVE
            }
            for ((token, session) in sessionsToEnd) {
                activePresentationSessions.remove(token)
                if (session.markClosedLocked()) {
                    sessionsToClose.add(session)
                }
            }
            currentWindowAreaMap.clear()
            currentWindowAreaMap.putAll(updatedWindowAreas)
        }
        for (session in sessionsToClose) {
            session.notifySessionEnded()
        }
        updateWindowAreaListeners()
    }

    /**
     * Updates [operation] to [status] on the [WindowArea] for [windowAreaToken].
     *
     * Notifies listeners registered via [addWindowAreasListener]. Ends any active presentation
     * session on [windowAreaToken] when [operation] is [OPERATION_PRESENT_ON_AREA] and [status] is
     * not [WINDOW_AREA_STATUS_ACTIVE].
     *
     * @param windowAreaToken token identifying the [WindowArea] to update
     * @param operation [WindowAreaCapability.Operation] to update
     * @param status new [WindowAreaCapability.Status] for [operation]
     * @throws IllegalArgumentException if no [WindowArea] with [windowAreaToken] exists, or if
     *   [operation] is [OPERATION_PRESENT_ON_AREA] and [status] is [WINDOW_AREA_STATUS_ACTIVE]
     *   without an active presentation session
     */
    internal fun updateWindowAreaCapabilityStatus(
        windowAreaToken: WindowAreaToken,
        operation: WindowAreaCapability.Operation,
        status: WindowAreaCapability.Status,
    ) {
        var sessionToClose: TestWindowAreaSessionPresenter? = null
        synchronized(lock) {
            val existingArea =
                currentWindowAreaMap[windowAreaToken]
                    ?: throw IllegalArgumentException("Invalid WindowAreaToken: $windowAreaToken")
            if (operation == OPERATION_PRESENT_ON_AREA) {
                requireValidPresentationStatusLocked(windowAreaToken, status)
            }
            currentWindowAreaMap[windowAreaToken] = existingArea.withCapability(operation, status)
            if (operation == OPERATION_PRESENT_ON_AREA && status != WINDOW_AREA_STATUS_ACTIVE) {
                activePresentationSessions.remove(windowAreaToken)?.let { session ->
                    if (session.markClosedLocked()) {
                        sessionToClose = session
                    }
                }
            }
        }
        sessionToClose?.notifySessionEnded()
        updateWindowAreaListeners()
    }

    /**
     * Returns the [View] currently presented on [windowAreaToken], or `null` if none is set.
     *
     * Reflects the latest [View] passed to [WindowAreaSessionPresenter.setContentView] while the
     * presentation session on [windowAreaToken] remains active.
     *
     * @param windowAreaToken token identifying the [WindowArea] to query
     * @return the currently presented [View], or `null` if no session is active or no view was set
     */
    internal fun getPresentedContentView(windowAreaToken: WindowAreaToken): View? {
        return synchronized(lock) { activePresentationSessions[windowAreaToken]?.presentedView }
    }

    override fun addWindowAreasListener(executor: Executor, listener: Consumer<List<WindowArea>>) {
        val registration: ListenerRegistration
        synchronized(lock) {
            if (listeners.any { it.consumer == listener }) {
                return
            }
            registration = ListenerRegistration(executor, listener)
            listeners.add(registration)
            registration.enqueue(currentWindowAreaMap.values.toList())
        }
        registration.scheduleDelivery()
    }

    override fun removeWindowAreasListener(listener: Consumer<List<WindowArea>>) {
        synchronized(lock) { listeners.removeAll { it.consumer == listener } }
    }

    override fun transferToWindowArea(windowAreaToken: WindowAreaToken?, activity: Activity) {
        synchronized(lock) {
            if (windowAreaToken == null) {
                val activeArea =
                    currentWindowAreaMap.values.firstOrNull { windowArea ->
                        windowArea.getCapability(OPERATION_TRANSFER_TO_AREA).status ==
                            WINDOW_AREA_STATUS_ACTIVE
                    } ?: return
                currentWindowAreaMap[activeArea.token] =
                    activeArea.withCapability(
                        OPERATION_TRANSFER_TO_AREA,
                        WINDOW_AREA_STATUS_AVAILABLE,
                    )
            } else {
                val windowArea =
                    currentWindowAreaMap[windowAreaToken]
                        ?: throw IllegalArgumentException(
                            "Invalid WindowAreaToken: $windowAreaToken"
                        )
                if (windowArea.type != TYPE_REAR_FACING) {
                    throw IllegalArgumentException("Invalid WindowArea type: ${windowArea.type}")
                }
                val transferStatus = windowArea.getCapability(OPERATION_TRANSFER_TO_AREA).status
                if (transferStatus == WINDOW_AREA_STATUS_ACTIVE) {
                    throw IllegalStateException(
                        "The WindowArea transfer feature is already active; pass null to " +
                            "WindowAreaController#transferToWindowArea to return to the " +
                            "default window area"
                    )
                }
                if (transferStatus != WINDOW_AREA_STATUS_AVAILABLE) {
                    throw IllegalStateException(
                        "The WindowArea feature is currently not available to be entered"
                    )
                }
                currentWindowAreaMap[windowAreaToken] =
                    windowArea.withCapability(OPERATION_TRANSFER_TO_AREA, WINDOW_AREA_STATUS_ACTIVE)
            }
        }
        updateWindowAreaListeners()
    }

    override fun presentContentOnWindowArea(
        windowAreaToken: WindowAreaToken,
        activity: Activity,
        executor: Executor,
        windowAreaPresentationSessionCallback: WindowAreaPresentationSessionCallback,
    ) {
        // Resolve the outcome under the lock, but dispatch callbacks outside of it so client code
        // never runs while the controller lock is held.
        val outcome: Result<TestWindowAreaSessionPresenter> =
            synchronized(lock) {
                if (activePresentationSessions.containsKey(windowAreaToken)) {
                    return@synchronized Result.failure(
                        IllegalStateException(
                            "Pending presentation session on this window area already in progress"
                        )
                    )
                }

                val windowArea = currentWindowAreaMap[windowAreaToken]
                if (windowArea?.type != TYPE_REAR_FACING) {
                    return@synchronized Result.failure(
                        IllegalArgumentException("Invalid WindowArea token")
                    )
                }

                if (
                    windowArea.getCapability(OPERATION_PRESENT_ON_AREA).status !=
                        WINDOW_AREA_STATUS_AVAILABLE
                ) {
                    return@synchronized Result.failure(
                        IllegalStateException(
                            "The WindowArea feature is currently not available to be entered"
                        )
                    )
                }

                val presenter =
                    TestWindowAreaSessionPresenter(
                        windowAreaToken = windowAreaToken,
                        activity = activity,
                        executor = executor,
                        callback = windowAreaPresentationSessionCallback,
                    )
                activePresentationSessions[windowAreaToken] = presenter

                currentWindowAreaMap[windowAreaToken] =
                    windowArea.withCapability(OPERATION_PRESENT_ON_AREA, WINDOW_AREA_STATUS_ACTIVE)
                Result.success(presenter)
            }
        val presenter = outcome.getOrElse { error ->
            executor.execute { windowAreaPresentationSessionCallback.onSessionEnded(error) }
            return
        }
        updateWindowAreaListeners()
        executor.execute { windowAreaPresentationSessionCallback.onSessionStarted(presenter) }
    }

    override fun getActivePresentationSession(
        windowAreaToken: WindowAreaToken
    ): WindowAreaSessionPresenter? {
        return synchronized(lock) { activePresentationSessions[windowAreaToken] }
    }

    private fun updateWindowAreaListeners() {
        val listenerCopy: List<ListenerRegistration>
        synchronized(lock) {
            val areas = currentWindowAreaMap.values.toList()
            listenerCopy = listeners.toList()
            // Enqueue under the controller lock so every listener receives snapshots in the same
            // order the state changes were committed.
            for (registration in listenerCopy) {
                registration.enqueue(areas)
            }
        }
        for (registration in listenerCopy) {
            registration.scheduleDelivery()
        }
    }

    /**
     * Pairs a listener with a sequential [Executor] and a FIFO queue of pending snapshots.
     *
     * Snapshots are enqueued in commit order while the controller lock is held. Each task
     * dispatched on [serialExecutor] delivers the oldest pending snapshot, so every update reaches
     * [consumer] exactly once and in order, even when the underlying executor is multi-threaded or
     * the controller is updated from several threads. The controller lock is never held while
     * [consumer] runs.
     *
     * Deliveries are serialized per listener via [AndroidXExecutors.serialExecutor]. If the
     * listener updates the controller from inside [Consumer.accept] on a direct executor, the newer
     * snapshot is queued and delivered after the current [Consumer.accept] call returns.
     */
    private class ListenerRegistration(
        executor: Executor,
        val consumer: Consumer<List<WindowArea>>,
    ) {
        private val serialExecutor = AndroidXExecutors.serialExecutor(executor)
        private val pending = ConcurrentLinkedQueue<List<WindowArea>>()

        /** Adds [areas] to the pending queue. Must be paired with one [scheduleDelivery] call. */
        fun enqueue(areas: List<WindowArea>) {
            pending.add(areas)
        }

        /** Schedules delivery of the oldest pending snapshot on [serialExecutor]. */
        fun scheduleDelivery() {
            serialExecutor.execute {
                val next = pending.poll()
                if (next != null) {
                    consumer.accept(next)
                }
            }
        }
    }

    @GuardedBy("lock")
    private fun requireValidWindowAreasLocked(windowAreas: List<WindowArea>) {
        requireUniqueTokens(windowAreas)
        for (windowArea in windowAreas) {
            requireValidPresentationStatusLocked(
                windowArea.token,
                windowArea.getCapability(OPERATION_PRESENT_ON_AREA).status,
            )
        }
    }

    @GuardedBy("lock")
    private fun requireValidPresentationStatusLocked(
        windowAreaToken: WindowAreaToken,
        status: WindowAreaCapability.Status,
    ) {
        require(
            status != WINDOW_AREA_STATUS_ACTIVE ||
                activePresentationSessions.containsKey(windowAreaToken)
        ) {
            "Cannot set OPERATION_PRESENT_ON_AREA to WINDOW_AREA_STATUS_ACTIVE without an " +
                "active presentation session. Use presentContentOnWindowArea to start a session."
        }
    }

    private fun requireUniqueTokens(windowAreas: List<WindowArea>) {
        require(windowAreas.distinctBy { it.token }.size == windowAreas.size) {
            "WindowAreas must have unique tokens"
        }
    }

    /** Returns a copy of this [WindowArea] with [operation] set to [status]. */
    private fun WindowArea.withCapability(
        operation: WindowAreaCapability.Operation,
        status: WindowAreaCapability.Status,
    ): WindowArea =
        WindowArea(
            windowMetrics = windowMetrics,
            type = type,
            token = token,
            capabilityMap = capabilityMap + (operation to WindowAreaCapability(operation, status)),
        )

    /**
     * Test [WindowAreaSessionPresenter] backed by an unshown [Dialog].
     *
     * The [Dialog] is created lazily the first time [context], [window], or [setContentView] is
     * used, so those calls must happen on a thread with a [android.os.Looper] (for example the main
     * thread or a Robolectric test thread). Starting the session itself has no such requirement.
     *
     * After [close], [window] returns `null` and [setContentView] is a no-op. [context] is
     * non-nullable, so it stays valid after [close], matching the production presenter. If it is
     * first accessed after [close], it still creates the [Dialog].
     */
    private inner class TestWindowAreaSessionPresenter(
        private val windowAreaToken: WindowAreaToken,
        activity: Activity,
        private val executor: Executor,
        private val callback: WindowAreaPresentationSessionCallback,
    ) : WindowAreaSessionPresenter {

        // Created lazily and never while holding the controller lock, since the Dialog constructor
        // requires a Looper and runs framework code.
        private val presentationDialog: Dialog by lazy { Dialog(activity) }

        override val context: Context
            get() = presentationDialog.context

        override val window: Window?
            get() {
                if (synchronized(lock) { isClosed }) {
                    return null
                }
                return presentationDialog.window
            }

        @GuardedBy("lock") private var isClosed = false

        @GuardedBy("lock")
        var presentedView: View? = null
            private set

        // Guards the order of session callbacks so onContainerVisibilityChanged(true) can never be
        // queued after onSessionEnded, even when setContentView and close race across threads.
        private val callbackLock = Any()

        @GuardedBy("callbackLock") private var visibilityNotified = false

        @GuardedBy("callbackLock") private var sessionEndNotified = false

        override fun setContentView(view: View) {
            synchronized(lock) {
                if (isClosed) {
                    return
                }
                presentedView = view
            }
            presentationDialog.setContentView(view)
            synchronized(callbackLock) {
                if (sessionEndNotified || visibilityNotified) {
                    return
                }
                visibilityNotified = true
                executor.execute { callback.onContainerVisibilityChanged(true) }
            }
        }

        override fun close() {
            synchronized(lock) {
                if (!markClosedLocked()) {
                    return
                }
                activePresentationSessions.remove(windowAreaToken, this)

                val existingArea = currentWindowAreaMap[windowAreaToken]
                if (
                    existingArea != null &&
                        existingArea.getCapability(OPERATION_PRESENT_ON_AREA).status ==
                            WINDOW_AREA_STATUS_ACTIVE
                ) {
                    currentWindowAreaMap[windowAreaToken] =
                        existingArea.withCapability(
                            OPERATION_PRESENT_ON_AREA,
                            WINDOW_AREA_STATUS_AVAILABLE,
                        )
                }
            }
            notifySessionEnded()
            updateWindowAreaListeners()
        }

        /** Marks this session closed. Returns `true` if it was open before this call. */
        @GuardedBy("lock")
        fun markClosedLocked(): Boolean {
            if (isClosed) {
                return false
            }
            isClosed = true
            presentedView = null
            return true
        }

        /**
         * Queues `onContainerVisibilityChanged(false)` (only if `true` was sent) followed by
         * `onSessionEnded(null)`. Call after [markClosedLocked] returns `true`, outside [lock].
         */
        fun notifySessionEnded() {
            synchronized(callbackLock) {
                if (sessionEndNotified) {
                    return
                }
                sessionEndNotified = true
                val wasContentVisible = visibilityNotified
                executor.execute {
                    if (wasContentVisible) {
                        callback.onContainerVisibilityChanged(false)
                    }
                    callback.onSessionEnded(null)
                }
            }
        }
    }
}
