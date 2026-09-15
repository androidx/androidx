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

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.Closeable
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Regression tests for scheduling delays on the app-provided task executor (b/555395666). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [Config.TARGET_SDK])
@DoNotInstrument
class WorkManagerTaskExecutorDelayTest {

    private val threadCount = AtomicInteger()
    private val threadFactory = ThreadFactory { runnable ->
        Thread(runnable, "$APP_EXECUTOR_THREAD_NAME-${threadCount.incrementAndGet()}").also {
            it.isDaemon = true
        }
    }
    private val appExecutor = CountingScheduledExecutorService(threadFactory)

    @After
    fun tearDown() {
        appExecutor.shutdownNow()
        appExecutor.awaitTermination(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    @Test
    fun delayOnTaskDispatcher_schedulesOnAppExecutor() {
        val taskExecutor = WorkManagerTaskExecutor(appExecutor)
        val resumedOn = awaitDelay(taskExecutor.taskCoroutineDispatcher)

        assertThat(appExecutor.scheduleCount.get()).isAtLeast(1)
        assertThat(resumedOn).startsWith(APP_EXECUTOR_THREAD_NAME)
    }

    @Test
    fun delayOnEventListenerDispatcher_schedulesOnAppExecutor() {
        val taskExecutor = WorkManagerTaskExecutor(appExecutor)
        val resumedOn = awaitDelay(taskExecutor.eventListenerDispatcher)

        assertThat(appExecutor.scheduleCount.get()).isAtLeast(1)
        assertThat(resumedOn).startsWith(APP_EXECUTOR_THREAD_NAME)
    }

    @Test
    fun delayOnTaskDispatcher_resumesSerially() {
        val taskExecutor = WorkManagerTaskExecutor(appExecutor)
        val done = CountDownLatch(COROUTINE_COUNT)
        val active = AtomicInteger()
        val maxConcurrent = AtomicInteger()
        val scope = CoroutineScope(taskExecutor.taskCoroutineDispatcher)
        val holdWindow = CountDownLatch(1)

        repeat(COROUTINE_COUNT) {
            scope.launch {
                delay(DELAY_MS)
                maxConcurrent.accumulateAndGet(active.incrementAndGet(), Math::max)
                try {
                    holdWindow.await(OVERLAP_WINDOW_MS, TimeUnit.MILLISECONDS)
                } finally {
                    active.decrementAndGet()
                    done.countDown()
                }
            }
        }
        assertThat(done.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        assertWithMessage("coroutines resumed concurrently").that(maxConcurrent.get()).isEqualTo(1)
    }

    @Test
    fun cancelledDelay_cancelsScheduledTask() {
        val taskExecutor = WorkManagerTaskExecutor(appExecutor)
        val resumed = AtomicBoolean(false)
        val completed = CountDownLatch(1)

        val job =
            CoroutineScope(taskExecutor.taskCoroutineDispatcher).launch {
                delay(LONG_DELAY_MS)
                resumed.set(true)
            }
        job.invokeOnCompletion { completed.countDown() }

        assertThat(appExecutor.scheduled.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        job.cancel()
        assertThat(completed.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        assertThat(resumed.get()).isFalse()
        assertThat(appExecutor.queue).isEmpty()
    }

    @Test
    fun delayWithNonScheduledAppExecutor_stillCompletes() {
        val taskExecutor = WorkManagerTaskExecutor(Executor { appExecutor.execute(it) })
        val resumedOn = awaitDelay(taskExecutor.taskCoroutineDispatcher)

        assertThat(appExecutor.scheduleCount.get()).isEqualTo(0)
        assertThat(resumedOn).startsWith(APP_EXECUTOR_THREAD_NAME)
    }

    @Test
    fun init_enablesRemoveOnCancelPolicyOnScheduledThreadPoolExecutor() {
        assertThat(appExecutor.removeOnCancelPolicy).isFalse()
        WorkManagerTaskExecutor(appExecutor)
        assertThat(appExecutor.removeOnCancelPolicy).isTrue()
    }

    @Test
    fun cancelledDelay_clearsContinuationReferenceWhenTombstoneRemains() {
        val tombstone = AtomicReference<Runnable>()
        val scheduled = CountDownLatch(1)
        val taskExecutor = WorkManagerTaskExecutor(capturingScheduler(tombstone, scheduled))
        val refQueue = ReferenceQueue<Any>()

        val weakRef =
            cancelDelayWithContextState(taskExecutor.taskCoroutineDispatcher, scheduled, refQueue)

        awaitGc(refQueue, weakRef)
        // Assert after awaitGc so tombstone stays strongly reachable across GC.
        assertThat(tombstone.get()).isNotNull()
        assertThat(weakRef.get()).isNull()
    }

    @Test
    fun closingTaskDispatcher_doesNotShutDownAppExecutor() {
        val taskExecutor = WorkManagerTaskExecutor(appExecutor)

        (taskExecutor.taskCoroutineDispatcher as Closeable).close()
        (taskExecutor.eventListenerDispatcher as Closeable).close()

        assertThat(appExecutor.isShutdown).isFalse()
        assertThat(awaitDelay(taskExecutor.taskCoroutineDispatcher))
            .startsWith(APP_EXECUTOR_THREAD_NAME)
        assertThat(appExecutor.scheduleCount.get()).isAtLeast(1)
    }

    @Test
    fun cancelAfterSchedulerFiresBeforeExecutorRuns_skipsCommand() {
        val queued = ArrayDeque<Runnable>()
        val queueingExecutor =
            object : SerialExecutor {
                override fun execute(command: Runnable) {
                    queued.add(command)
                }

                override fun hasPendingTasks(): Boolean = queued.isNotEmpty()
            }
        val capturedTask = AtomicReference<Runnable>()
        val adapter =
            SerialScheduledExecutorService(queueingExecutor, capturingScheduler(capturedTask))
        val ran = AtomicBoolean(false)

        val future = adapter.schedule({ ran.set(true) }, DELAY_MS, TimeUnit.MILLISECONDS)
        capturedTask.get()!!.run()
        assertThat(queued).hasSize(1)

        assertThat(future.cancel(false)).isTrue()
        assertThat(future.isCancelled).isTrue()
        assertThat(future.isDone).isTrue()
        assertThat(future.cancel(false)).isFalse()
        queued.poll()!!.run()
        assertThat(ran.get()).isFalse()
    }

    @Test
    fun shutdownWhileDelayPending_resumesInlineOnSchedulerThreadAndCancelsOnNextDispatch() {
        val scheduled = CountDownLatch(1)
        val initialTaskDone = CountDownLatch(1)
        val allowFire = CountDownLatch(1)
        val schedulerThread = AtomicReference<Thread>()
        val rawExecutor =
            object : ScheduledThreadPoolExecutor(2, threadFactory) {
                override fun execute(command: Runnable) =
                    super.execute {
                        try {
                            command.run()
                        } finally {
                            initialTaskDone.countDown()
                        }
                    }

                override fun schedule(
                    command: Runnable,
                    delay: Long,
                    unit: TimeUnit,
                ): ScheduledFuture<*> {
                    val wrapped =
                        if (delay <= 0) command
                        else
                            Runnable {
                                assertThat(allowFire.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
                                    .isTrue()
                                schedulerThread.set(Thread.currentThread())
                                command.run()
                            }
                    return super.schedule(wrapped, delay, unit).also {
                        if (delay > 0) scheduled.countDown()
                    }
                }
            }
        val taskExecutor = WorkManagerTaskExecutor(rawExecutor)
        val activeAfterDelay = AtomicBoolean(false)
        val resumedThread = AtomicReference<Thread>()
        val completed = CountDownLatch(1)
        val caught = AtomicReference<Throwable>()

        try {
            CoroutineScope(taskExecutor.taskCoroutineDispatcher).launch {
                try {
                    delay(DELAY_MS)
                    activeAfterDelay.set(isActive)
                    resumedThread.set(Thread.currentThread())
                    yield()
                } catch (e: CancellationException) {
                    caught.set(e)
                } finally {
                    completed.countDown()
                }
            }

            // Wait until delay() is scheduled and SerialExecutorImpl is idle before shutting down.
            assertThat(scheduled.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
            assertThat(initialTaskDone.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
            rawExecutor.shutdown()
            allowFire.countDown()

            assertThat(completed.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
            assertThat(activeAfterDelay.get()).isTrue()
            assertThat(resumedThread.get()).isSameInstanceAs(schedulerThread.get())
            assertThat(caught.get()).isInstanceOf(CancellationException::class.java)
            assertThat(
                    generateSequence(caught.get()) { it.cause }
                        .any { it is RejectedExecutionException }
                )
                .isTrue()
        } finally {
            allowFire.countDown()
            rawExecutor.shutdownNow()
            rawExecutor.awaitTermination(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    @Test
    fun withTimeoutWhileSerialExecutorBusy_queuesCancellationBehindInFlightTask() {
        val inFlightStarted = CountDownLatch(1)
        val releaseInFlight = CountDownLatch(1)
        val timeoutFiredOnScheduler = CountDownLatch(1)
        val activeAfterTimeoutFired = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        val completed = CountDownLatch(1)
        val observingScheduler =
            object : ScheduledExecutorService by appExecutor {
                override fun schedule(
                    command: Runnable,
                    delay: Long,
                    unit: TimeUnit,
                ): ScheduledFuture<*> =
                    appExecutor.schedule(
                        {
                            command.run()
                            timeoutFiredOnScheduler.countDown()
                        },
                        delay,
                        unit,
                    )
            }

        try {
            CoroutineScope(WorkManagerTaskExecutor(observingScheduler).taskCoroutineDispatcher)
                .launch {
                    try {
                        withTimeout(DELAY_MS) {
                            inFlightStarted.countDown()
                            assertThat(
                                    releaseInFlight.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                                )
                                .isTrue()
                            activeAfterTimeoutFired.set(isActive)
                            awaitCancellation()
                        }
                    } catch (_: TimeoutCancellationException) {
                        timedOut.set(true)
                    } finally {
                        completed.countDown()
                    }
                }

            assertThat(inFlightStarted.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
            assertThat(timeoutFiredOnScheduler.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
                .isTrue()
            releaseInFlight.countDown()

            assertThat(completed.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
            assertThat(appExecutor.scheduleCount.get()).isAtLeast(1)
            assertThat(activeAfterTimeoutFired.get()).isTrue()
            assertThat(timedOut.get()).isTrue()
        } finally {
            releaseInFlight.countDown()
        }
    }

    @Test
    fun delayAfterSchedulerShutdown_cancelsCoroutineWithRejectedExecutionCause() {
        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val caught = AtomicReference<Throwable>()

        CoroutineScope(WorkManagerTaskExecutor(appExecutor).taskCoroutineDispatcher).launch {
            try {
                started.countDown()
                assertThat(proceed.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
                delay(DELAY_MS)
            } catch (e: CancellationException) {
                caught.set(e)
            } finally {
                completed.countDown()
            }
        }

        assertThat(started.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        appExecutor.shutdown()
        proceed.countDown()

        assertThat(completed.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        assertThat(caught.get()).isInstanceOf(CancellationException::class.java)
        assertThat(
                generateSequence(caught.get()) { it.cause }.any { it is RejectedExecutionException }
            )
            .isTrue()
    }

    private fun awaitDelay(dispatcher: CoroutineDispatcher): String {
        val resumedOn = AtomicReference<String>()
        val latch = CountDownLatch(1)
        CoroutineScope(dispatcher).launch {
            delay(DELAY_MS)
            resumedOn.set(Thread.currentThread().name)
            latch.countDown()
        }
        assertThat(latch.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        return resumedOn.get()!!
    }

    // Separate frame so neither scope, job, nor state stays strongly referenced on the caller
    // stack.
    private fun cancelDelayWithContextState(
        dispatcher: CoroutineDispatcher,
        scheduled: CountDownLatch,
        refQueue: ReferenceQueue<Any>,
    ): WeakReference<Any> {
        val state = Any()
        val weakRef = WeakReference(state, refQueue)
        val completed = CountDownLatch(1)
        val job =
            CoroutineScope(dispatcher + StateContextElement(state)).launch { delay(LONG_DELAY_MS) }
        job.invokeOnCompletion { completed.countDown() }

        assertThat(scheduled.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        job.cancel()
        assertThat(completed.await(AWAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        return weakRef
    }

    private fun awaitGc(refQueue: ReferenceQueue<Any>, weakRef: WeakReference<Any>) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(AWAIT_TIMEOUT_MS)
        while (System.nanoTime() < deadline) {
            System.gc()
            if (refQueue.remove(GC_POLL_MS) != null || weakRef.get() == null) return
        }
        fail("state was not collected within $AWAIT_TIMEOUT_MS ms")
    }

    private fun capturingScheduler(
        capturedTask: AtomicReference<Runnable>,
        scheduled: CountDownLatch? = null,
    ): ScheduledExecutorService =
        object : ScheduledExecutorService by appExecutor {
            override fun schedule(
                command: Runnable,
                delay: Long,
                unit: TimeUnit,
            ): ScheduledFuture<*> {
                capturedTask.set(command)
                return appExecutor.schedule({}, LONG_DELAY_MS, TimeUnit.MILLISECONDS).also {
                    scheduled?.countDown()
                }
            }
        }

    private class StateContextElement(val state: Any) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<StateContextElement>
    }

    private class CountingScheduledExecutorService(threadFactory: ThreadFactory) :
        ScheduledThreadPoolExecutor(THREAD_POOL_SIZE, threadFactory) {
        val scheduleCount = AtomicInteger()
        val scheduled = CountDownLatch(1)

        override fun schedule(
            command: Runnable,
            delay: Long,
            unit: TimeUnit,
        ): ScheduledFuture<*> {
            val future = super.schedule(command, delay, unit)
            if (delay > 0) {
                scheduleCount.incrementAndGet()
                scheduled.countDown()
            }
            return future
        }
    }

    private companion object {
        const val DELAY_MS = 50L
        const val LONG_DELAY_MS = 60_000L
        const val AWAIT_TIMEOUT_MS = 10_000L
        const val GC_POLL_MS = 50L
        const val COROUTINE_COUNT = 10
        const val OVERLAP_WINDOW_MS = 25L
        const val THREAD_POOL_SIZE = 4
        const val APP_EXECUTOR_THREAD_NAME = "app-scheduled-executor"
    }
}
