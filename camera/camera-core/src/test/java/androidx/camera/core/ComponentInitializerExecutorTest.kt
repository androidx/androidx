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

package androidx.camera.core

import androidx.camera.core.impl.utils.executor.CameraXExecutors
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class ComponentInitializerExecutorTest {

    @Test
    fun noConfiguredExecutor_runsTasksOnOwnedThread() {
        val executor = ComponentInitializerExecutor(null)

        val thread = runAndGetThread(executor)

        assertThat(executor.usesConfiguredExecutor()).isFalse()
        assertThat(thread.name).isEqualTo("CameraX-component_init")
        executor.shutdown().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    @Test
    fun directConfiguredExecutor_runsTasksOnOwnedThread() {
        // Executors that run tasks inline, by identity or by behavior.
        for (directExecutor in listOf(CameraXExecutors.directExecutor(), Executor { it.run() })) {
            val executor = ComponentInitializerExecutor(directExecutor)

            val thread = runAndGetThread(executor)

            assertThat(executor.usesConfiguredExecutor()).isFalse()
            assertThat(thread.name).isEqualTo("CameraX-component_init")
            executor.shutdown().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }

    @Test
    fun configuredExecutor_runsTasksOnIt() {
        val queuedTasks = mutableListOf<Runnable>()
        val executor = ComponentInitializerExecutor { queuedTasks.add(it) }
        var ran = false

        executor.execute { ran = true }

        assertThat(executor.usesConfiguredExecutor()).isTrue()
        // The first task is the probe that checks whether the executor runs tasks inline.
        assertThat(queuedTasks).hasSize(2)
        queuedTasks.last().run()
        assertThat(ran).isTrue()
    }

    @Test
    fun configuredExecutor_isNotUsedUntilTaskIsSubmitted() {
        val queuedTasks = mutableListOf<Runnable>()

        ComponentInitializerExecutor { queuedTasks.add(it) }

        assertThat(queuedTasks).isEmpty()
    }

    @Test
    fun shutdown_withoutTasks_completesImmediately() {
        val executor = ComponentInitializerExecutor(null)

        assertThat(executor.shutdown().isDone).isTrue()
    }

    @Test
    fun shutdown_rejectsNewTasks() {
        for (configuredExecutor in listOf<Executor?>(null, Executor {})) {
            val executor = ComponentInitializerExecutor(configuredExecutor)

            executor.shutdown()

            assertThrows(RejectedExecutionException::class.java) { executor.execute {} }
        }
    }

    @Test
    fun shutdown_waitsForRunningTaskAndThread() {
        // Arrange: a task that blocks until it's released.
        val executor = ComponentInitializerExecutor(null)
        val taskStarted = CountDownLatch(1)
        val releaseTask = CountDownLatch(1)
        val threadRef = AtomicReference<Thread>()
        executor.execute {
            threadRef.set(Thread.currentThread())
            taskStarted.countDown()
            releaseTask.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        assertThat(taskStarted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()

        // Act.
        val shutdownFuture = executor.shutdown()

        // Assert: the shutdown completes only after the task, and the thread then ends.
        assertThat(shutdownFuture.isDone).isFalse()
        releaseTask.countDown()
        shutdownFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        threadRef.get().join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS))
        assertThat(threadRef.get().isAlive).isFalse()
    }

    @Test
    fun idleThread_exits() {
        val executor = ComponentInitializerExecutor(null)

        val thread = runAndGetThread(executor)

        // The thread exits by itself once it has been idle for KEEP_ALIVE_MS.
        thread.join(ComponentInitializerExecutor.KEEP_ALIVE_MS + TimeUnit.SECONDS.toMillis(5))
        assertThat(thread.isAlive).isFalse()
        executor.shutdown().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    private fun runAndGetThread(executor: Executor): Thread {
        val threadRef = AtomicReference<Thread>()
        val done = CountDownLatch(1)
        executor.execute {
            threadRef.set(Thread.currentThread())
            done.countDown()
        }
        assertThat(done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
        return threadRef.get()
    }

    private companion object {
        private const val TIMEOUT_SECONDS = 5L
    }
}
