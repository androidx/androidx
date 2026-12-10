/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.room3.autoclose

import android.os.SystemClock
import androidx.annotation.GuardedBy
import androidx.room3.concurrent.AtomicInt
import androidx.sqlite.SQLiteConnection
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * This class is responsible for automatically closing (on a timer started when there are no
 * remaining references) connections of a [AutoClosingSQLiteDriver]. When all connections are closed
 * the database is considered closed.
 *
 * It is important to ensure that the reference count is incremented when using any of the database
 * connections from the [AutoClosingSQLiteDriver] this closer belongs to.
 */
internal class AutoCloser(
    private val config: AutoCloserConfig,
    private val watch: Watch = Watch { SystemClock.uptimeMillis() },
) {
    private val lock = ReentrantLock()
    @GuardedBy("lock") private val connections = mutableSetOf<AutoClosingSQLiteConnection>()

    /**
     * Active reference count (`>= 0`), or [CLOSED] if explicitly closed.
     *
     * Transition between using or not references, `0` to `1` and `1` to `0` will require using
     * [lock] for auto-close synchronization. For other reference count transitions, no lock is
     * required, keeping ref counting operations lock-free.
     */
    private val referenceCount = AtomicInt(0)
    @GuardedBy("lock") private var lastReferenceTimestamp = 0L
    @GuardedBy("lock") private var autoCloseJob: Job? = null
    @GuardedBy("lock") private var autoCloseGeneration = 0L

    private lateinit var coroutineScope: CoroutineScope

    // Callback for when all connections are closed (database is closed)
    private lateinit var onAutoCloseCallback: () -> Unit
    // Callback for when a database connection is re-opened
    private lateinit var onAutoOpenCallback: (SQLiteConnection) -> Unit

    /**
     * Sets the scope to launch the timer coroutine. Since an instance of this class is created
     * during [androidx.room3.RoomDatabase.init] and is needed for the connection manager, before
     * Room's scope is created, we use this function to initialize the scope and break the dep
     * cycle.
     */
    fun initCoroutineScope(coroutineScope: CoroutineScope) {
        this.coroutineScope = coroutineScope
    }

    /** Increments the usage count. An increment should be followed by a decrement. */
    fun incrementCount() {
        // Fast path: increment lock-free while active (count > 0).
        val previous = referenceCount.getAndUpdate { count -> if (count > 0) count + 1 else count }
        check(previous != CLOSED) { "Attempting to use an already closed database." }
        if (previous > 0) {
            return
        }
        // Slow path: transitioning 0 -> 1 requires lock to synchronize with auto-close.
        lock.withLock {
            val lockedPrevious = referenceCount.getAndUpdate { count ->
                if (count >= 0) count + 1 else count
            }
            check(lockedPrevious != CLOSED) { "Attempting to use an already closed database." }
            autoCloseJob?.cancel()
            autoCloseJob = null
        }
    }

    /**
     * Decrements the usage count. At least one increment must have been done before a decrement,
     * otherwise this functions throw due to unbalanced invocations.
     */
    fun decrementCount() {
        // Fast path: decrement lock-free while at least one reference remains (count > 1).
        val previous = referenceCount.getAndUpdate { count -> if (count > 1) count - 1 else count }
        if (previous == CLOSED || previous > 1) {
            return
        }
        check(previous > 0) { "Unbalanced reference count." }
        // Slow path: transitioning 1 -> 0 requires lock to schedule auto-close safely.
        lock.withLock {
            val lockedPrevious = referenceCount.getAndUpdate { count ->
                if (count > 0) count - 1 else count
            }
            if (lockedPrevious == CLOSED) {
                return
            }
            check(lockedPrevious > 0) { "Unbalanced reference count." }
            if (lockedPrevious == 1) {
                lastReferenceTimestamp = watch.getMillis()
                val generation = ++autoCloseGeneration
                autoCloseJob?.cancel()
                autoCloseJob = coroutineScope.launch {
                    delay(config.timeoutInMs)
                    autoCloseConnections(generation)
                }
            }
        }
    }

    fun dispatchOnAutoOpenCallback(connection: SQLiteConnection) {
        onAutoOpenCallback.invoke(connection)
    }

    /**
     * Checks if the database is open.
     *
     * A database is considered open if there is at least one connection that has not been closed,
     * either due to auto-close or explicitly being closed.
     */
    fun isOpen(): Boolean {
        return lock.withLock { connections.any { !it.isAutoClosed() } }
    }

    /**
     * Registers an auto-closing connection.
     *
     * All connections opened by the [AutoClosingSQLiteDriver] for which an instance of this class
     * belongs to should register its connections.
     */
    fun register(connection: AutoClosingSQLiteConnection) {
        lock.withLock { connections.add(connection) }
    }

    /**
     * Unregisters an auto-closing connection.
     *
     * Only explicitly closed connections should be unregistered.
     */
    fun unregister(connection: AutoClosingSQLiteConnection) {
        lock.withLock { connections.remove(connection) }
    }

    /**
     * Sets a callback to be invoked when the database has been auto-closed. This callback needs to
     * be lightweight since it is run while holding a lock.
     */
    fun setAutoCloseCallback(callback: () -> Unit) {
        onAutoCloseCallback = callback
    }

    /**
     * Sets a callback to be invoked whenever a connection is re-opened after being auto-closed,
     * thus requiring configuration.
     */
    fun setAutoOpenCallback(callback: (SQLiteConnection) -> Unit) {
        onAutoOpenCallback = callback
    }

    fun close() {
        lock.withLock {
            if (referenceCount.getAndSet(CLOSED) == CLOSED) {
                return
            }
            autoCloseJob?.cancel()
            autoCloseJob = null
            // Copy connections since explicitly closing them will cause them to unregister,
            // removing them from the original list.
            val connectionsToClose = connections.toList()
            connectionsToClose.forEach { it.close() }
            check(connections.isEmpty())
        }
    }

    private fun autoCloseConnections(generation: Long) {
        if (referenceCount.get() != 0) {
            return
        }
        lock.withLock {
            if (referenceCount.get() != 0 || generation != autoCloseGeneration) {
                return
            }
            if (watch.getMillis() - lastReferenceTimestamp < config.timeoutInMs) {
                // An increment + decrement beat us to closing the database. We will not close the
                // database, and there should be at least one more auto-close job launched.
                return
            }
            autoCloseJob = null
            connections.forEach { it.autoClose() }
            onAutoCloseCallback.invoke()
        }
    }

    /** Represents a counting time tracker function. */
    fun interface Watch {
        fun getMillis(): Long
    }

    private companion object {
        private const val CLOSED = -1
    }
}
