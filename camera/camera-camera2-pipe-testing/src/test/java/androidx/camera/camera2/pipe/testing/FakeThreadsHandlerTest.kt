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

package androidx.camera.camera2.pipe.testing

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Robolectric tests for [FakeThreads.camera2Handler]; kept separate from [FakeThreadsTest] so
 * pure-Kotlin dispatcher tests stay on host JUnit4.
 */
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class FakeThreadsHandlerTest {
    @Test
    // Robolectric JVM test; asserts the handler thread quits after runTest completes.
    @Suppress("KotlinRunTestResultUnused")
    fun fromTestScope_camera2HandlerUsesDaemonThreadAndQuitsOnCompletion() {
        val testScope = TestScope()
        val threads = FakeThreads.fromTestScope(testScope)
        lateinit var handlerThread: Thread

        testScope.runTest {
            val handler = threads.camera2Handler
            handlerThread = handler.looper.thread
            assertThat(handlerThread.isDaemon).isTrue()
            assertThat(handlerThread.isAlive).isTrue()

            val executedLatch = CountDownLatch(1)
            val executedThread = AtomicReference<Thread>()
            handler.post {
                executedThread.set(Thread.currentThread())
                executedLatch.countDown()
            }
            shadowOf(handler.looper).idle()
            assertThat(executedLatch.await(THREAD_QUIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
            assertThat(executedThread.get()).isSameInstanceAs(handlerThread)

            // Queue a far-future delayed task to verify quitSafely() discards future messages.
            handler.postDelayed({}, FUTURE_DELAY_MS)
        }

        assertThreadQuits(handlerThread)
    }

    @Test
    fun fromDispatcher_camera2HandlerUsesDaemonThreadAndQuitsOnScopeCancel() {
        val threads = FakeThreads.fromDispatcher(StandardTestDispatcher())
        val handlerThread = threads.camera2Handler.looper.thread

        try {
            assertThat(handlerThread.isDaemon).isTrue()
            assertThat(handlerThread.isAlive).isTrue()
        } finally {
            threads.cameraPipeScope.cancel()
        }

        assertThreadQuits(handlerThread)
    }

    @Test
    fun alreadyCompletedScope_camera2HandlerQuitsThreadWithoutThrowing() {
        val threads = FakeThreads.fromDispatcher(StandardTestDispatcher())
        threads.cameraPipeScope.cancel()

        val handlerThread = threads.camera2Handler.looper.thread
        assertThreadQuits(handlerThread)
    }

    private fun assertThreadQuits(thread: Thread) {
        thread.join(THREAD_QUIT_TIMEOUT_MS)
        assertWithMessage(
                "Expected ${thread.name} to exit within $THREAD_QUIT_TIMEOUT_MS ms after scope completion"
            )
            .that(thread.isAlive)
            .isFalse()
    }

    private companion object {
        private const val THREAD_QUIT_TIMEOUT_MS = 5_000L
        private const val FUTURE_DELAY_MS = 60_000L
    }
}
