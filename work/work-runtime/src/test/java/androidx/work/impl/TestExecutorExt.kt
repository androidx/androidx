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

package androidx.work.impl

import android.os.Looper
import androidx.work.impl.utils.taskexecutor.SerialExecutor
import java.util.WeakHashMap
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

internal const val DEFAULT_TEST_TIMEOUT_SECONDS = 30L
internal val DEFAULT_TEST_TIMEOUT = DEFAULT_TEST_TIMEOUT_SECONDS.seconds

/**
 * Blocks until [this] executor has executed all currently queued tasks, including any tasks
 * transitively enqueued while draining.
 *
 * Safe for concurrent callers probing the same [SerialExecutor] instance from outside threads, as
 * active waiters share a single tail probe instead of re-enqueueing against each other (distinct
 * wrapper instances delegating to the same underlying queue are not coordinated). Must not be
 * called from a thread that is currently executing a task on [this] executor: the caller's barrier
 * task is queued behind the running task while the task blocks waiting for completion, so the call
 * can only end by timing out.
 */
internal fun SerialExecutor.awaitIdle(timeout: Duration = DEFAULT_TEST_TIMEOUT) {
    val coord = idleCoordinator()
    val waiter = IdleWaiter()
    coord.lock.withLock { coord.waiters.add(waiter) }
    val completed: Boolean
    try {
        execute {
            val pending = hasPendingTasks()
            val scheduleTail =
                coord.lock.withLock {
                    waiter.barrierReached = true
                    if (!coord.tailProbeScheduled) {
                        if (pending) {
                            if (coord.hasUnsatisfiedReachedWaitersLocked()) {
                                coord.tailProbeScheduled = true
                                true
                            } else {
                                false
                            }
                        } else {
                            coord.satisfyReachedWaitersLocked()
                            false
                        }
                    } else {
                        false
                    }
                }
            if (scheduleTail) {
                scheduleTailProbe(coord)
            }
        }
        var remainingNanos = timeout.inWholeNanoseconds
        completed =
            coord.lock.withLock {
                while (!waiter.satisfied) {
                    if (remainingNanos <= 0L) {
                        return@withLock false
                    }
                    remainingNanos = coord.idleCondition.awaitNanos(remainingNanos)
                }
                true
            }
    } finally {
        coord.lock.withLock { coord.waiters.remove(waiter) }
    }
    assertTrue("Timed out waiting for SerialExecutor to become idle", completed)
}

/**
 * Drains queued tasks on [WorkManagerImpl.workTaskExecutor] and due messages on the Robolectric
 * main looper repeatedly until neither has currently runnable tasks (delayed main-looper messages
 * scheduled for the future are not advanced).
 *
 * Must be called from the Robolectric main (test) thread, and assumes no work is concurrently in
 * flight on external threads (for example, callers using `SynchronousExecutor` for
 * `Configuration.Builder.setExecutor`), since [SerialExecutor.hasPendingTasks] only reflects queued
 * serial tasks rather than an actively executing task. The [timeout] bounds the
 * [SerialExecutor.awaitIdle] waits and cross-executor loop iterations, not synchronous execution
 * inside a single `ShadowLooper.idle()` call.
 */
internal fun WorkManagerImpl.drainExecutors(timeout: Duration = DEFAULT_TEST_TIMEOUT) {
    val startNanos = System.nanoTime()
    val timeoutNanos = timeout.inWholeNanoseconds
    do {
        val remainingNanos = timeoutNanos - (System.nanoTime() - startNanos)
        assertTrue("Timed out waiting to drain executors", remainingNanos > 0)
        shadowOf(Looper.getMainLooper()).idle()
        workTaskExecutor.serialTaskExecutor.awaitIdle(remainingNanos.nanoseconds)
    } while (
        workTaskExecutor.serialTaskExecutor.hasPendingTasks() ||
            !shadowOf(Looper.getMainLooper()).isIdle
    )
}

private class IdleWaiter {
    var barrierReached = false
    var satisfied = false
}

private class IdleCoordinator {
    val lock = ReentrantLock()
    val idleCondition: Condition = lock.newCondition()
    val waiters = ArrayList<IdleWaiter>()
    var tailProbeScheduled = false

    fun hasUnsatisfiedReachedWaitersLocked(): Boolean = waiters.any {
        it.barrierReached && !it.satisfied
    }

    fun satisfyReachedWaitersLocked() {
        var signalled = false
        for (waiter in waiters) {
            if (waiter.barrierReached && !waiter.satisfied) {
                waiter.satisfied = true
                signalled = true
            }
        }
        if (signalled) {
            idleCondition.signalAll()
        }
    }
}

private val idleCoordinatorsLock = Any()
private val idleCoordinators = WeakHashMap<SerialExecutor, IdleCoordinator>()

private fun SerialExecutor.idleCoordinator(): IdleCoordinator =
    synchronized(idleCoordinatorsLock) { idleCoordinators.getOrPut(this) { IdleCoordinator() } }

private fun SerialExecutor.scheduleTailProbe(coord: IdleCoordinator) {
    execute {
        val pending = hasPendingTasks()
        val reschedule =
            coord.lock.withLock {
                if (pending && coord.hasUnsatisfiedReachedWaitersLocked()) {
                    true
                } else {
                    coord.tailProbeScheduled = false
                    if (!pending) {
                        coord.satisfyReachedWaitersLocked()
                    }
                    false
                }
            }
        if (reschedule) {
            scheduleTailProbe(coord)
        }
    }
}
