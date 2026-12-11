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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.impl.utils.SerialExecutorImpl
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.impl.utils.taskexecutor.SerialExecutor
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(manifest = Config.NONE, minSdk = 24)
@RunWith(RobolectricTestRunner::class)
class TestExecutorExtTest {

    private lateinit var executor: ExecutorService
    private var wm: WorkManagerImpl? = null

    @Before
    fun setUp() {
        executor = Executors.newSingleThreadExecutor()
    }

    @After
    fun tearDown() {
        try {
            wm?.let { instance ->
                instance.drainExecutors()
                instance.close()
                shadowOf(Looper.getMainLooper()).idle()
                executor.submit {}.get(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            }
        } finally {
            wm = null
            try {
                executor.shutdownNow()
                assertTrue(
                    executor.awaitTermination(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                )
            } finally {
                WorkManagerImpl.resetInstanceForTesting()
            }
        }
    }

    private fun createWorkManager(): WorkManagerImpl {
        val context: Context = ApplicationProvider.getApplicationContext()
        shadowOf(context.getSystemService(UserManager::class.java)).setUserUnlocked(true)
        val configuration =
            Configuration.Builder()
                .setTaskExecutor(executor)
                .setExecutor(SynchronousExecutor())
                .setGreedySchedulerEnabled(false)
                .build()
        return WorkManagerImpl(context, configuration).also { wm = it }
    }

    @Test
    fun awaitIdle_drainsTransitivelyEnqueuedTasks() {
        val rawSerialExecutor = SerialExecutorImpl(executor)
        val blocker = CountDownLatch(1)
        val started = CountDownLatch(1)
        val unblocked = AtomicBoolean(false)
        val executeCount = AtomicInteger(0)
        val serialExecutor =
            object : SerialExecutor by rawSerialExecutor {
                override fun execute(command: Runnable) {
                    rawSerialExecutor.execute(command)
                    // 1 = initial blocked task; 2 = awaitIdle's barrier probe. Releasing `blocker`
                    // only after the probe is queued guarantees task 2 and task 3 are enqueued
                    // behind the probe, deterministically exercising multi-hop re-probing.
                    if (executeCount.incrementAndGet() == 2) {
                        blocker.countDown()
                    }
                }
            }
        val events = CopyOnWriteArrayList<Int>()

        try {
            serialExecutor.execute {
                started.countDown()
                unblocked.set(blocker.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                events.add(1)
                serialExecutor.execute {
                    events.add(2)
                    serialExecutor.execute { events.add(3) }
                }
            }

            assertTrue(started.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            serialExecutor.awaitIdle()

            assertTrue(unblocked.get())
            assertEquals(listOf(1, 2, 3), events)
            assertEquals(6, executeCount.get())
            assertFalse(serialExecutor.hasPendingTasks())
        } finally {
            blocker.countDown()
        }
    }

    @Test
    fun awaitIdle_afterTimeout_subsequentAwaitIdleSucceeds() {
        val rawSerialExecutor = SerialExecutorImpl(executor)
        val secondIdleQueued = CountDownLatch(1)
        val executeCount = AtomicInteger(0)
        val serialExecutor =
            object : SerialExecutor by rawSerialExecutor {
                override fun execute(command: Runnable) {
                    rawSerialExecutor.execute(command)
                    // 1 = blocking task, 2 = timed-out barrier, 3 = second awaitIdle barrier
                    if (executeCount.incrementAndGet() == 3) {
                        secondIdleQueued.countDown()
                    }
                }
            }
        val blocker = CountDownLatch(1)
        val started = CountDownLatch(1)
        val unblocked = AtomicBoolean(false)
        var unblocker: Thread? = null

        try {
            serialExecutor.execute {
                started.countDown()
                unblocked.set(blocker.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            }
            assertTrue(started.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))

            // Time out while the first barrier is still queued behind the active task, then
            // enqueue a second `awaitIdle` and wait on `secondIdleQueued` before releasing
            // `blocker` so both barriers coexist in the queue without livelocking.
            assertThrows(AssertionError::class.java) {
                serialExecutor.awaitIdle(timeout = 10.milliseconds)
            }

            unblocker =
                Thread {
                    if (secondIdleQueued.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                        blocker.countDown()
                    }
                }
                    .also { it.start() }

            serialExecutor.awaitIdle()
            assertTrue(unblocked.get())
            assertFalse(serialExecutor.hasPendingTasks())
        } finally {
            secondIdleQueued.countDown()
            blocker.countDown()
            unblocker?.let { thread ->
                thread.join(TimeUnit.SECONDS.toMillis(DEFAULT_TEST_TIMEOUT_SECONDS))
                assertFalse(thread.isAlive)
            }
        }
    }

    @Test
    fun awaitIdle_afterTimeoutWithTailProbeScheduled_subsequentAwaitIdleSucceeds() {
        val rawSerialExecutor = SerialExecutorImpl(executor)
        val firstBlocker = CountDownLatch(1)
        val secondBlocker = CountDownLatch(1)
        val firstTaskStarted = CountDownLatch(1)
        val secondTaskStarted = CountDownLatch(1)
        val tailProbeQueued = CountDownLatch(1)
        val firstUnblocked = AtomicBoolean(false)
        val secondUnblocked = AtomicBoolean(false)
        val tailProbeQueuedInTime = AtomicBoolean(false)
        val executeCount = AtomicInteger(0)
        val serialExecutor =
            object : SerialExecutor by rawSerialExecutor {
                override fun execute(command: Runnable) {
                    rawSerialExecutor.execute(command)
                    // 1 = initial task, 2 = timed-out barrier, 3 = task enqueued behind barrier,
                    // 4 = tail probe scheduled by barrier 1.
                    val count = executeCount.incrementAndGet()
                    if (count == 2) {
                        firstBlocker.countDown()
                        // Ensure barrier 1 has run and queued the tail probe before awaitIdle's
                        // short timeout window begins.
                        tailProbeQueuedInTime.set(
                            tailProbeQueued.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        )
                    } else if (count == 4) {
                        tailProbeQueued.countDown()
                    }
                }
            }

        try {
            serialExecutor.execute {
                firstTaskStarted.countDown()
                firstUnblocked.set(
                    firstBlocker.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                )
                serialExecutor.execute {
                    secondTaskStarted.countDown()
                    secondUnblocked.set(
                        secondBlocker.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    )
                }
            }
            assertTrue(firstTaskStarted.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))

            // Barrier 1 runs while task 2 is queued behind it, scheduling a tail probe before
            // task 2 blocks until after awaitIdle times out.
            assertThrows(AssertionError::class.java) {
                serialExecutor.awaitIdle(timeout = 200.milliseconds)
            }
            assertTrue(tailProbeQueuedInTime.get())
            assertTrue(secondTaskStarted.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            assertEquals(4, executeCount.get())

            secondBlocker.countDown()
            serialExecutor.awaitIdle()

            assertTrue(firstUnblocked.get())
            assertTrue(secondUnblocked.get())
            assertFalse(serialExecutor.hasPendingTasks())
        } finally {
            firstBlocker.countDown()
            secondBlocker.countDown()
            tailProbeQueued.countDown()
        }
    }

    @Test
    fun awaitIdle_concurrentCallers_bothCompleteWithoutLivelock() {
        val rawSerialExecutor = SerialExecutorImpl(executor)
        val bothProbesQueued = CountDownLatch(1)
        val executeCount = AtomicInteger(0)
        val serialExecutor =
            object : SerialExecutor by rawSerialExecutor {
                override fun execute(command: Runnable) {
                    rawSerialExecutor.execute(command)
                    // 1 = blocking task, 2 = caller 1 barrier, 3 = caller 2 barrier
                    if (executeCount.incrementAndGet() == 3) {
                        bothProbesQueued.countDown()
                    }
                }
            }
        val blocker = CountDownLatch(1)
        val started = CountDownLatch(1)
        val unblocked = AtomicBoolean(false)
        val events = CopyOnWriteArrayList<Int>()
        val callerPool = Executors.newFixedThreadPool(2)

        try {
            serialExecutor.execute {
                started.countDown()
                unblocked.set(blocker.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                events.add(1)
                serialExecutor.execute { events.add(2) }
            }
            assertTrue(started.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))

            val caller1 = callerPool.submit(Callable { serialExecutor.awaitIdle() })
            val caller2 = callerPool.submit(Callable { serialExecutor.awaitIdle() })

            assertTrue(bothProbesQueued.await(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            blocker.countDown()

            caller1.get(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            caller2.get(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)

            assertTrue(unblocked.get())
            assertEquals(listOf(1, 2), events)
            assertFalse(serialExecutor.hasPendingTasks())
        } finally {
            blocker.countDown()
            callerPool.shutdownNow()
            assertTrue(callerPool.awaitTermination(DEFAULT_TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
        }
    }

    @Test
    fun drainExecutors_drainsTaskAndMainThreadPingPong() {
        val wm = createWorkManager()
        val mainHandler = Handler(Looper.getMainLooper())
        val completed = CopyOnWriteArrayList<String>()

        wm.workTaskExecutor.executeOnTaskThread {
            completed.add("task-1")
            mainHandler.post {
                completed.add("main-1")
                wm.workTaskExecutor.executeOnTaskThread {
                    completed.add("task-2")
                    mainHandler.post { completed.add("main-2") }
                }
            }
        }

        wm.drainExecutors()

        assertEquals(listOf("task-1", "main-1", "task-2", "main-2"), completed)
        assertFalse(wm.workTaskExecutor.serialTaskExecutor.hasPendingTasks())
        assertTrue(shadowOf(Looper.getMainLooper()).isIdle)
    }

    @Test
    fun drainExecutors_unendingPingPong_throwsAssertionErrorOnTimeout() {
        val wm = createWorkManager()
        val mainHandler = Handler(Looper.getMainLooper())
        val keepSpinning = AtomicBoolean(true)

        try {
            // Drain initial WorkManagerImpl startup work (e.g. ForceStopRunnable) before starting
            // the self-perpetuating ping-pong loop.
            wm.drainExecutors()

            lateinit var pingTask: Runnable
            pingTask = Runnable {
                if (keepSpinning.get()) {
                    mainHandler.post {
                        if (keepSpinning.get()) {
                            wm.workTaskExecutor.executeOnTaskThread(pingTask)
                        }
                    }
                }
            }
            wm.workTaskExecutor.executeOnTaskThread(pingTask)

            val error =
                assertThrows(AssertionError::class.java) {
                    wm.drainExecutors(timeout = 100.milliseconds)
                }
            assertTrue(
                "Unexpected failure message: ${error.message}",
                error.message?.contains("Timed out") == true,
            )
        } finally {
            keepSpinning.set(false)
        }
    }
}
