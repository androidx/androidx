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

package androidx.appstate.dataflow

import androidx.annotation.GuardedBy
import androidx.appstate.dataflow.concurrent.ReentrantLock
import androidx.appstate.dataflow.concurrent.withLock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import kotlin.reflect.KClass

private typealias EventHandler = (Any) -> Unit

/**
 * Receiver scope available inside [Reducer.reduce] for registering event handlers and dispatching
 * events to the active reducer's upstream dependencies.
 */
@Stable
public class ReducerScope internal constructor(private val lock: ReentrantLock) {
    @GuardedBy("lock") private var isActive: Boolean = true
    @GuardedBy("lock") private val handlers = mutableListOf<EventHandlerRegistration>()
    /**
     * Tracks active upstream [ReducerScope]s grouped by dependency parameter position.
     * - Outer list index matches the zero-based `dep1..dep5` slot from
     *   [androidx.appstate.dataflow.dsl.reducerFactory], keeping lazy
     *   [androidx.appstate.dataflow.dsl.lookupOf] parameters ordered ahead of later
     *   [androidx.appstate.dataflow.dsl.dataOf] parameters even when keys change dynamically.
     * - Inner list holds each active upstream [ReducerScope] in that slot (one entry for
     *   [androidx.appstate.dataflow.dsl.dataOf]; zero or more in activation order for
     *   [androidx.appstate.dataflow.dsl.lookupOf], allowing duplicates so removing one lookup keeps
     *   other active lookups of the same key).
     */
    @GuardedBy("lock") private val dependencySlots = mutableListOf<MutableList<ReducerScope>>()

    /**
     * Registers [handler] to handle dispatched events of type [E] (including subtypes) while this
     * call remains in composition.
     *
     * Within a single reducer, exact runtime type matches (`event::class == E::class`) take
     * precedence over subtype matches (`event is E`), breaking ties by registration order. Updating
     * [handler] across recompositions refreshes the invoked callback without changing its
     * registration order.
     *
     * Event handling will be performed on the calling thread.
     *
     * @param E the event type matched by this registration.
     * @param handler non-composable callback invoked when a matching event is dispatched to this
     *   reducer.
     */
    @Composable
    public inline fun <reified E : Any> EventEffect(noinline handler: (event: E) -> Unit) {
        EventEffect(E::class, handler)
    }

    /**
     * Registers [handler] to handle dispatched events of [eventType] (including subtypes) while
     * this call remains in composition.
     *
     * Within a single reducer, exact runtime type matches (`event::class == eventType`) take
     * precedence over subtype matches (`eventType.isInstance(event)`), breaking ties by
     * registration order. Updating [handler] across recompositions refreshes the invoked callback
     * without changing its registration order.
     *
     * Event handling will be performed on the calling thread.
     *
     * @param E the event type matched by this registration.
     * @param eventType the [KClass] of events matched by this registration.
     * @param handler non-composable callback invoked when a matching event is dispatched to this
     *   reducer.
     */
    @Composable
    public fun <E : Any> EventEffect(eventType: KClass<E>, handler: (event: E) -> Unit) {
        @Suppress("UNCHECKED_CAST") val castHandler = handler as EventHandler
        val registration =
            remember(this, eventType) { EventHandlerRegistration(eventType, castHandler) }
        SideEffect { updateHandler(registration, castHandler) }
        DisposableEffect(this, registration) {
            addHandler(registration)
            onDispose { removeHandler(registration) }
        }
    }

    /**
     * Synchronously dispatches [event] to this reducer's active upstream dependencies.
     *
     * Event handling will be performed on the calling thread. The event is not delivered to this
     * reducer's own [EventEffect] registrations; instead, it is searched breadth-first across this
     * reducer's active upstream dependencies in declaration order and delivered only to the first
     * matching handler.
     *
     * @param event the event to dispatch.
     */
    // TODO convert to channel to handle back pressure
    public fun sendEvent(event: Any) {
        dispatchEvent(event, includeSelf = false)
    }

    internal fun dispatchEvent(event: Any, includeSelf: Boolean = true) {
        val queue = ArrayDeque<ReducerScope>()
        val visited = mutableSetOf<ReducerScope>()
        visited.add(this)
        if (includeSelf) {
            queue.addLast(this)
        } else {
            lock.withLock {
                if (!isActive) return@withLock
                searchDependencyHandlers(visited, queue)
            }
        }
        while (queue.isNotEmpty()) {
            val scope = queue.removeFirst()
            val handler = scope.matchEventHandler(event, visited, queue)
            if (handler != null) {
                handler(event)
                return
            }
        }
    }

    private fun matchEventHandler(
        event: Any,
        visited: MutableSet<ReducerScope>,
        queue: ArrayDeque<ReducerScope>,
    ): EventHandler? = lock.withLock {
        if (!isActive) return@withLock null
        var subtypeMatch: EventHandlerRegistration? = null
        for (i in handlers.indices) {
            val registration = handlers[i]
            if (registration.eventType == event::class) {
                // Same type match priority, return immediately
                return@withLock registration.handler
            }
            if (subtypeMatch == null && registration.eventType.isInstance(event)) {
                // Record first found subtype match, lower priority
                subtypeMatch = registration
            }
        }
        if (subtypeMatch != null) return@withLock subtypeMatch.handler
        // No event handler in this reducer, search dependencies.
        searchDependencyHandlers(visited, queue)
        null
    }

    @GuardedBy("lock")
    private fun searchDependencyHandlers(
        visited: MutableSet<ReducerScope>,
        queue: ArrayDeque<ReducerScope>,
    ) {
        for (slotIndex in dependencySlots.indices) {
            val slot = dependencySlots[slotIndex]
            for (targetIndex in slot.indices) {
                val target = slot[targetIndex]
                if (visited.add(target)) {
                    queue.addLast(target)
                }
            }
        }
    }

    private fun addHandler(registration: EventHandlerRegistration) {
        lock.withLock {
            if (isActive) {
                handlers.add(registration)
            }
        }
    }

    private fun updateHandler(registration: EventHandlerRegistration, handler: EventHandler) {
        lock.withLock {
            if (isActive) {
                registration.handler = handler
            }
        }
    }

    private fun removeHandler(registration: EventHandlerRegistration) {
        lock.withLock { handlers.remove(registration) }
    }

    internal fun addDependency(slotIndex: Int, target: ReducerScope) {
        lock.withLock {
            if (!isActive) return@withLock
            while (dependencySlots.size <= slotIndex) {
                dependencySlots.add(mutableListOf())
            }
            dependencySlots[slotIndex].add(target)
        }
    }

    internal fun removeDependency(slotIndex: Int, target: ReducerScope) {
        lock.withLock { dependencySlots.getOrNull(slotIndex)?.remove(target) }
    }

    internal fun deactivate() {
        lock.withLock {
            isActive = false
            handlers.clear()
            dependencySlots.clear()
        }
    }

    private class EventHandlerRegistration(
        val eventType: KClass<*>,
        var handler: EventHandler,
    )
}
