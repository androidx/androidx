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

// ConcurrentHashMap's lost-update bug only affects Lollipop, which is below this library's minSdk.
@file:Suppress("BanConcurrentHashMap")

package androidx.xr.runtime

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * Manages the system of available [XrDevice]s (the host device and any connected XR peripherals)
 * and dispatches callbacks when the XR device system changes.
 *
 * Each device has a single [XrDevice] in the application, so every [XrDeviceManager] instance
 * reports the same [XrDevice] for it. A device is only reported once its [XrDevice] is fully
 * initialized.
 *
 * Use [create] to get an instance, and call [close] when it is no longer needed. Keep at least one
 * [XrDeviceManager] open for as long as the [XrDevice]s obtained from it are in use; closing the
 * last open instance releases the resources backing those [XrDevice]s.
 */
// Intentionally does not implement AutoCloseable so callers don't scope it with use {} and
// unexpectedly release XrDevices that are still in use.
@Suppress("NotCloseable")
public class XrDeviceManager
private constructor(private val tracker: DeviceTracker, coroutineContext: CoroutineContext) {
    private val closed = AtomicBoolean(false)

    // Uses a child SupervisorJob so cancelling the caller's Job closes this instance, while close()
    // or a failing listener doesn't cancel the caller's Job or sibling listeners.
    private val coroutineScope =
        CoroutineScope(coroutineContext + SupervisorJob(parent = coroutineContext[Job]))

    private val preferredDeviceListeners = ConcurrentHashMap<(XrDevice?) -> Unit, Job>()

    private val deviceConnectionCallbacks = ConcurrentHashMap<XrDeviceConnectionCallback, Job>()

    /**
     * Returns all currently available [XrDevice]s connected to the system, in no guaranteed order.
     * Suspends until the [XrDevice]s of the available devices are created.
     *
     * Creating [XrDevice]s can block and runs on the dispatcher from the `coroutineContext` passed
     * to [create], or on the caller's dispatcher if none was specified. Avoid calling this from the
     * main thread unless a non-main dispatcher was passed to [create].
     *
     * Use [getPreferredDevice] to obtain the system's currently preferred [XrDevice].
     *
     * Projected devices require SDK >= 37 to be discoverable as an [XrDevice].
     *
     * @return all currently available [XrDevice]s
     * @throws IllegalStateException if this [XrDeviceManager] has been closed
     */
    public suspend fun getAvailableDevices(): List<XrDevice> {
        checkNotClosed()
        return tracker.getAvailableDevices(coroutineScope.coroutineContext)
    }

    /**
     * Returns the system's currently preferred connected [XrDevice] for the given [formFactor] (for
     * example, the most-recently active connected Projected device or XR headset for
     * [FormFactor.HEAD_MOUNTED], or the host phone for [FormFactor.HANDHELD]), or `null` if no
     * device matching [formFactor] is currently connected. Suspends until the [XrDevice]s of the
     * available devices are created.
     *
     * Creating [XrDevice]s can block and runs on the dispatcher from the `coroutineContext` passed
     * to [create], or on the caller's dispatcher if none was specified. Avoid calling this from the
     * main thread unless a non-main dispatcher was passed to [create].
     *
     * Projected devices require SDK >= 37 to be discoverable as an [XrDevice].
     *
     * @param formFactor the [FormFactor] to query the preferred device for
     * @return the preferred [XrDevice] for [formFactor], or `null` if none is connected
     * @throws IllegalStateException if this [XrDeviceManager] has been closed
     */
    public suspend fun getPreferredDevice(formFactor: FormFactor): XrDevice? =
        getAvailableDevices().getPreferredDevice(formFactor)

    /**
     * Adds a [listener] to receive updates when the system's preferred [XrDevice] for the given
     * [formFactor] changes.
     *
     * The preferred device is the system's currently preferred connected [XrDevice] for
     * [formFactor] (for example, the most-recently active connected projected device or XR headset
     * for [FormFactor.HEAD_MOUNTED], or the host phone for [FormFactor.HANDHELD]), or `null` if no
     * device matching [formFactor] is currently connected.
     *
     * The [listener] lambda is called with the current preferred device once the [XrDevice]s of the
     * available devices are created, and then whenever it changes. It runs in the
     * `coroutineContext` passed to [create]. Adding a listener that is already added has no effect.
     *
     * Projected devices require SDK >= 37 to be discoverable as an [XrDevice].
     *
     * @param formFactor the [FormFactor] to observe preferred device changes for
     * @param listener the listener lambda to add
     * @throws IllegalStateException if this [XrDeviceManager] has been closed
     */
    public fun addPreferredDeviceChangedListener(
        formFactor: FormFactor,
        listener: (XrDevice?) -> Unit,
    ) {
        register(preferredDeviceListeners, listener) {
            tracker
                .observeAvailableDevices(coroutineScope.coroutineContext)
                .map { it.getPreferredDevice(formFactor) }
                .distinctUntilChanged()
                .collect { device ->
                    currentCoroutineContext().ensureActive()
                    listener(device)
                }
        }
    }

    /**
     * Removes a previously added preferred device changed [listener].
     *
     * The listener isn't called with updates that are still queued when this is called, but a call
     * that's already running on another thread can still finish after this returns. This function
     * is a no-op if the listener is not currently registered.
     *
     * @param listener the listener function to remove
     */
    public fun removePreferredDeviceChangedListener(listener: (XrDevice?) -> Unit) {
        unregister(preferredDeviceListeners, listener)
    }

    /**
     * Adds a [callback] to receive updates when [XrDevice]s connect to or disconnect from the XR
     * device system.
     *
     * [XrDeviceConnectionCallback.onAvailableDeviceConnected] is called for each currently
     * available [XrDevice] once the [XrDevice]s of the available devices are created. The
     * [callback] runs in the `coroutineContext` passed to [create]. Adding a callback that is
     * already added has no effect.
     *
     * Projected devices require SDK >= 37 to be discoverable as an [XrDevice].
     *
     * @param callback the [XrDeviceConnectionCallback] to add
     * @throws IllegalStateException if this [XrDeviceManager] has been closed
     */
    // Callbacks run on the dispatcher passed to create() instead of an Executor passed here.
    @Suppress("ExecutorRegistration")
    public fun addXrDeviceConnectionCallback(callback: XrDeviceConnectionCallback) {
        register(deviceConnectionCallbacks, callback) {
            var connectedDevices = emptyList<XrDevice>()
            tracker.observeAvailableDevices(coroutineScope.coroutineContext).collect {
                availableDevices ->
                for (device in connectedDevices) {
                    if (device !in availableDevices) {
                        currentCoroutineContext().ensureActive()
                        callback.onAvailableDeviceDisconnected(device)
                    }
                }
                for (device in availableDevices) {
                    if (device !in connectedDevices) {
                        currentCoroutineContext().ensureActive()
                        callback.onAvailableDeviceConnected(device)
                    }
                }
                connectedDevices = availableDevices
            }
        }
    }

    /**
     * Removes a previously added [callback].
     *
     * The callback isn't called with updates that are still queued when this is called, but a call
     * that's already running on another thread can still finish after this returns. This function
     * is a no-op if the callback is not currently added.
     *
     * @param callback the [XrDeviceConnectionCallback] to remove
     */
    public fun removeXrDeviceConnectionCallback(callback: XrDeviceConnectionCallback) {
        unregister(deviceConnectionCallbacks, callback)
    }

    /**
     * Closes this [XrDeviceManager], stopping all registered listeners and callbacks and releasing
     * its resources. When the last open [XrDeviceManager] in the application is closed, the
     * resources backing the [XrDevice]s obtained from it are also released.
     *
     * Listeners and callbacks aren't called with updates that are still queued when this is called,
     * but a call that's already running on another thread can still finish after this returns.
     * Calling this function doesn't cancel any [Job] in the `coroutineContext` passed to [create].
     * Subsequent calls to this function have no effect.
     */
    public fun close() {
        if (closed.compareAndSet(false, true)) {
            coroutineScope.cancel()
            tracker.unregisterManager()
        }
    }

    private fun checkNotClosed() {
        check(!closed.get()) { "XrDeviceManager is closed." }
    }

    /**
     * Registers [listener] in [registrations], unless it is already registered, and starts
     * [collectUpdates]. [listener] is unregistered when its coroutine completes, including if it
     * throws, is cancelled, or was created on an already-cancelled scope.
     */
    private fun <T : Any> register(
        registrations: ConcurrentHashMap<T, Job>,
        listener: T,
        collectUpdates: suspend () -> Unit,
    ) {
        checkNotClosed()
        val listenerJob = coroutineScope.launch(start = CoroutineStart.LAZY) { collectUpdates() }
        // Registers the job before starting it, so that a listener that stops right away, for
        // example on an immediate dispatcher, is still unregistered.
        if (registrations.putIfAbsent(listener, listenerJob) == null) {
            listenerJob.invokeOnCompletion { registrations.remove(listener, listenerJob) }
            listenerJob.start()
        } else {
            listenerJob.cancel()
        }
    }

    /** Stops collecting updates for [listener] and removes it from [registrations], if present. */
    private fun <T : Any> unregister(registrations: ConcurrentHashMap<T, Job>, listener: T) {
        registrations.remove(listener)?.cancel()
    }

    public companion object {
        /**
         * Creates an [XrDeviceManager] for the application.
         *
         * Each call returns a new, lightweight instance with its own listeners, callbacks, and
         * dispatcher; all instances in an application share the same underlying device tracking and
         * [XrDevice] instances. Only the application context of [context] is retained.
         *
         * The returned instance runs its listeners, its callbacks, and its background work, such as
         * creating [XrDevice]s, in [coroutineContext]. If [coroutineContext] has no
         * [kotlinx.coroutines.CoroutineDispatcher], as with the default [EmptyCoroutineContext],
         * listeners and callbacks run on [kotlinx.coroutines.Dispatchers.Default], while
         * [XrDeviceManager.getAvailableDevices] and [XrDeviceManager.getPreferredDevice] run on the
         * caller's dispatcher. The background work can block, so [coroutineContext] shouldn't use a
         * dispatcher that runs on the main thread.
         *
         * If [coroutineContext] contains a [Job], cancelling it closes this instance, stopping its
         * listeners and callbacks and releasing its resources. Calling [close] stops them without
         * cancelling that [Job]. The passed [Job] will not complete until this instance is closed
         * or the [Job] is cancelled.
         *
         * @param context a [Context] associated with the current device
         * @param coroutineContext the [CoroutineContext] that runs the returned instance's
         *   listeners, callbacks, and background work. Defaults to [EmptyCoroutineContext].
         * @return a new [XrDeviceManager] instance
         */
        @JvmStatic
        @JvmOverloads
        public fun create(
            context: Context,
            coroutineContext: CoroutineContext = EmptyCoroutineContext,
        ): XrDeviceManager {
            @OptIn(ExperimentalXrFlagsApi::class) XrFlags.freezeAndPublish()
            val tracker = DeviceTracker.getInstance(context)
            return XrDeviceManager(tracker, coroutineContext).also { manager ->
                tracker.registerManager()
                // Closes this instance if the caller's Job is cancelled so its tracker reference is
                // released automatically.
                manager.coroutineScope.coroutineContext.job.invokeOnCompletion { manager.close() }
            }
        }

        /** Returns the last device in this list with [formFactor], or `null` if there's none. */
        private fun List<XrDevice>.getPreferredDevice(formFactor: FormFactor): XrDevice? =
            lastOrNull {
                it.formFactor == formFactor
            }
    }
}
