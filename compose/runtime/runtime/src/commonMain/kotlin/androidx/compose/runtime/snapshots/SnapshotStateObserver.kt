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

package androidx.compose.runtime.snapshots

import androidx.collection.mutableObjectListOf
import androidx.compose.runtime.TestOnly
import androidx.compose.runtime.internal.currentThreadId
import androidx.compose.runtime.internal.currentThreadName
import androidx.compose.runtime.platform.makeSynchronizedObject
import androidx.compose.runtime.platform.synchronized
import androidx.compose.runtime.requirePrecondition
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

/**
 * Helper class to efficiently observe snapshot state reads. See [observeReads] for more details.
 *
 * NOTE: This class is not thread-safe, so implementations should not reuse observer between
 * different threads to avoid race conditions.
 */
@Suppress("NotCloseable") // we can't implement AutoCloseable from commonMain
public class SnapshotStateObserver(private val onChangedExecutor: (callback: () -> Unit) -> Unit) {
    private val pendingChanges = SnapshotChangeQueue()
    private var sendingNotifications = false

    private val applyObserver: (Set<Any>, Snapshot) -> Unit = { applied, _ ->
        pendingChanges.add(applied)
        if (drainChanges()) sendNotifications()
    }

    /**
     * Drain the pending changes from the pending changes queue invalidating any scope maps that
     * contain objects in any of the sets. Return true if changes were found.
     *
     * This immediately returns with false if notifications are already being sent. It is the
     * responsibility of any user of this function to ensure that the queue is re-checked after
     * dispatching notifications.
     */
    private fun drainChanges(): Boolean {
        // Don't modify the scope maps while notifications are being sent either by the caller or
        // on another thread
        if (synchronized(observedScopeMapsLock) { sendingNotifications }) return false

        // Remove all pending changes and return true if any of the objects are observed
        var hasValues = false
        while (true) {
            val notifications = pendingChanges.remove() ?: return hasValues
            forEachScopeMap { scopeMap ->
                hasValues = scopeMap.recordInvalidation(notifications) || hasValues
            }
        }
    }

    /**
     * Send any pending notifications. Uses [onChangedExecutor] to schedule this work.
     *
     * This method should only be called if, and only if, a call to `drainChanges()` returns `true`.
     */
    private fun sendNotifications() {
        onChangedExecutor {
            while (true) {
                synchronized(observedScopeMapsLock) {
                    if (!sendingNotifications) {
                        sendingNotifications = true
                        try {
                            observedScopeMaps.forEach { scopeMap ->
                                scopeMap.notifyInvalidatedScopes()
                            }
                        } finally {
                            sendingNotifications = false
                        }
                    }
                }

                // If any changes arrived while we were notifying, send the new changes.
                if (!drainChanges()) break
            }
        }
    }

    /** The observer used by this [SnapshotStateObserver] during [observeReads]. */
    private val readObserver: (Any) -> Unit = { state ->
        if (!isPaused) {
            synchronized(observedScopeMapsLock) { currentMap!!.recordRead(state) }
        }
    }

    /**
     * List of all [ObservedScopeMap]s. When [observeReads] is called, there will be a
     * [ObservedScopeMap] associated with its [ObservedScopeMap.onChanged] callback in this list.
     * The list only grows.
     */
    private val observedScopeMaps = mutableObjectListOf<ObservedScopeMap>()
    private val observedScopeMapsLock = makeSynchronizedObject()

    /**
     * Helper for synchronized iteration over [observedScopeMaps]. All observed reads should happen
     * on the same thread, but snapshots can be applied on a different thread, requiring
     * synchronization.
     */
    private inline fun forEachScopeMap(block: (ObservedScopeMap) -> Unit) {
        synchronized(observedScopeMapsLock) { observedScopeMaps.forEach(block) }
    }

    private inline fun removeScopeMapIf(block: (ObservedScopeMap) -> Boolean) {
        synchronized(observedScopeMapsLock) { observedScopeMaps.removeIf(block) }
    }

    /** Method to call when unsubscribing from the apply observer. */
    private var applyUnsubscribe: ObserverHandle? = null

    /**
     * `true` when [withNoObservations] is called and read observations should not be considered
     * invalidations for the current scope.
     */
    private var isPaused = false

    /**
     * The [ObservedScopeMap] that should be added to when a model is read during [observeReads].
     */
    private var currentMap: ObservedScopeMap? = null

    /** Thread id that has set the [currentMap] */
    private var currentMapThreadId = -1L

    /**
     * Executes [block], observing state object reads during its execution.
     *
     * The [scope] and [onValueChangedForScope] are associated with any values that are read so that
     * when those values change, [onValueChangedForScope] will be called with the [scope] parameter.
     *
     * Observation can be paused with [Snapshot.withoutReadObservation].
     *
     * @param scope value associated with the observed scope.
     * @param onValueChangedForScope is called with the [scope] when value read within [block] has
     *   been changed. For repeated observations, it is more performant to pass the same instance of
     *   the callback, as [observedScopeMaps] grows with each new callback instance.
     * @param block to observe reads within.
     */
    public fun <T : Any> observeReads(
        scope: T,
        onValueChangedForScope: (T) -> Unit,
        block: () -> Unit,
    ) {
        val scopeMap: ObservedScopeMap

        val oldPaused: Boolean
        val oldMap: ObservedScopeMap?
        val oldThreadId: Long
        val currentThreadId = currentThreadId()

        withScopeMapLock {
            scopeMap = ensureMap(onValueChangedForScope)
            oldPaused = isPaused
            oldMap = currentMap
            oldThreadId = currentMapThreadId
        }

        if (oldThreadId != -1L) {
            requirePrecondition(oldThreadId == currentThreadId) {
                "Detected multithreaded access to SnapshotStateObserver: " +
                    "previousThreadId=$oldThreadId), " +
                    "currentThread={id=${currentThreadId}, name=${currentThreadName()}}. " +
                    "Note that observation on multiple threads in layout/draw is not supported. " +
                    "Make sure your measure/layout/draw for each Owner (AndroidComposeView) " +
                    "is executed on the same thread."
            }
        }

        try {
            withScopeMapLock {
                isPaused = false
                currentMap = scopeMap
                currentMapThreadId = currentThreadId
            }

            scopeMap.observe(scope, readObserver, block)
        } finally {
            withScopeMapLock {
                currentMap = oldMap
                isPaused = oldPaused
                currentMapThreadId = oldThreadId
            }
        }
    }

    /**
     * Forces compiler to understand InvocationKind.EXACTLY_ONCE which is guaranteed by each
     * implementation of `synchronized`
     */
    @Suppress("LEAKED_IN_PLACE_LAMBDA", "BanInlineOptIn")
    @OptIn(ExperimentalContracts::class)
    private inline fun <T> withScopeMapLock(block: () -> T): T {
        @Suppress("WRONG_INVOCATION_KIND")
        contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
        return synchronized(observedScopeMapsLock, block)
    }

    /**
     * Stops observing state object reads while executing [block]. State object reads may be
     * restarted by calling [observeReads] inside [block].
     */
    @Deprecated(
        "Replace with Snapshot.withoutReadObservation()",
        ReplaceWith(
            "Snapshot.withoutReadObservation(block)",
            "androidx.compose.runtime.snapshots.Snapshot",
        ),
    )
    public fun withNoObservations(block: () -> Unit) {
        val oldPaused = isPaused
        isPaused = true
        try {
            block()
        } finally {
            isPaused = oldPaused
        }
    }

    /**
     * Clears all state read observations for a given [scope]. This clears values for all
     * `onValueChangedForScope` callbacks passed in [observeReads].
     */
    public fun clear(scope: Any) {
        removeScopeMapIf {
            it.clearScopeObservations(scope)
            !it.hasScopeObservations()
        }
    }

    /**
     * Remove observations using [predicate] to identify scopes to be removed. This is used when a
     * scope is no longer in the hierarchy and should not receive any callbacks.
     */
    public fun clearIf(predicate: (scope: Any) -> Boolean) {
        removeScopeMapIf { scopeMap ->
            scopeMap.removeScopeIf(predicate)
            !scopeMap.hasScopeObservations()
        }
    }

    /** Starts watching for state commits. */
    public fun start() {
        applyUnsubscribe = Snapshot.registerApplyObserver(applyObserver)
    }

    /** Stops watching for state commits. */
    public fun stop() {
        applyUnsubscribe?.dispose()
    }

    /**
     * This method is only used for testing. It notifies that [changes] have been made on
     * [snapshot].
     */
    @TestOnly
    public fun notifyChanges(changes: Set<Any>, snapshot: Snapshot) {
        applyObserver(changes, snapshot)
    }

    /** Remove all observations. */
    public fun clear() {
        forEachScopeMap { scopeMap -> scopeMap.clear() }
    }

    /**
     * Returns the [ObservedScopeMap] within [observedScopeMaps] associated with [onChanged] or a
     * newly- inserted one if it doesn't exist.
     *
     * Must be called inside a synchronized block.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> ensureMap(onChanged: (T) -> Unit): ObservedScopeMap {
        val currentMap = currentMap
        if (currentMap?.onChanged === onChanged) return currentMap

        val scopeMap = observedScopeMaps.firstOrNull { it.onChanged === onChanged }
        if (scopeMap == null) {
            val map = ObservedScopeMap(onChanged as ((Any) -> Unit))
            observedScopeMaps += map
            return map
        }
        return scopeMap
    }
}
