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

package androidx.work.impl.utils.taskexecutor

import androidx.work.Logger
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * [ScheduledExecutorService] adapter for `Executor.asCoroutineDispatcher()` that executes tasks on
 * [serialExecutor] while scheduling delays and timeouts on [scheduler] instead of falling back to
 * `kotlinx.coroutines.DefaultExecutor` (b/555395666).
 *
 * Fired tasks are dispatched back through [serialExecutor] to keep coroutines serialized (so
 * `withTimeout` cancellations also queue behind in-flight work). If [serialExecutor] rejects
 * synchronously at firing time (e.g. after shutdown), the task runs inline on the scheduler thread
 * so code up to the next suspension point runs uncancelled before the next dispatch hits standard
 * cancellation. [shutdown] and [shutdownNow] are no-ops so closing the dispatcher never shuts down
 * the app-provided [scheduler].
 */
internal class SerialScheduledExecutorService(
    private val serialExecutor: SerialExecutor,
    private val scheduler: ScheduledExecutorService,
) : AbstractExecutorService(), ScheduledExecutorService {

    init {
        if (scheduler is ScheduledThreadPoolExecutor) {
            scheduler.removeOnCancelPolicy = true
        }
    }

    override fun execute(command: Runnable) = serialExecutor.execute(command)

    override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> {
        val task = ScheduledDispatchTask(serialExecutor, command)
        return ClearOnCancelScheduledFuture(scheduler.schedule(task, delay, unit), task)
    }

    override fun <V> schedule(
        callable: Callable<V>,
        delay: Long,
        unit: TimeUnit,
    ): ScheduledFuture<V> = throw UnsupportedOperationException("schedule(Callable) not supported")

    override fun scheduleAtFixedRate(
        command: Runnable,
        initialDelay: Long,
        period: Long,
        unit: TimeUnit,
    ): ScheduledFuture<*> = throw UnsupportedOperationException("scheduleAtFixedRate not supported")

    override fun scheduleWithFixedDelay(
        command: Runnable,
        initialDelay: Long,
        delay: Long,
        unit: TimeUnit,
    ): ScheduledFuture<*> =
        throw UnsupportedOperationException("scheduleWithFixedDelay not supported")

    override fun shutdown() {
        // No-op: closing the dispatcher must not shut down the app-provided scheduler.
    }

    override fun shutdownNow(): List<Runnable> = emptyList()

    // Lifecycle queries reflect the app-managed scheduler rather than the no-op shutdown() above.
    override fun isShutdown(): Boolean = scheduler.isShutdown

    override fun isTerminated(): Boolean = scheduler.isTerminated

    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean =
        scheduler.awaitTermination(timeout, unit)

    private class ScheduledDispatchTask(
        private val executor: Executor,
        command: Runnable,
    ) : AtomicReference<Runnable?>(command), Runnable {
        override fun run() {
            if (get() == null) return
            try {
                executor.execute { getAndSet(null)?.run() }
            } catch (e: RejectedExecutionException) {
                // If already cleared, the command itself threw on an inline executor (or was
                // cancelled); rethrow instead of re-running.
                val task = getAndSet(null) ?: throw e
                Logger.get()
                    .warning(TAG, "Serial executor rejected scheduled task; running inline", e)
                task.run()
            }
        }
    }

    // isDone() becomes true once the scheduler fires (even while queued on serialExecutor) and
    // get() after an adapter-level cancel returns normally; kotlinx only calls cancel(false).
    private class ClearOnCancelScheduledFuture<V>(
        private val delegate: ScheduledFuture<V>,
        private val taskRef: AtomicReference<*>,
    ) : ScheduledFuture<V> by delegate {
        @Volatile private var cancelled = false

        override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
            val cleared = taskRef.getAndSet(null) != null
            val delegateCancelled = delegate.cancel(mayInterruptIfRunning)
            if (cleared || delegateCancelled) {
                cancelled = true
                return true
            }
            return false
        }

        override fun isCancelled(): Boolean = cancelled || delegate.isCancelled

        override fun isDone(): Boolean = cancelled || delegate.isDone
    }

    private companion object {
        private val TAG = Logger.tagWithPrefix("SerialScheduledExec")
    }
}
