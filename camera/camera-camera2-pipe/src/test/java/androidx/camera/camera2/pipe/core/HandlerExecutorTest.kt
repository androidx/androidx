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

package androidx.camera.camera2.pipe.core

import android.os.Handler
import android.os.HandlerThread
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
internal class HandlerExecutorTest {
    private val handlerThread = HandlerThread("HandlerExecutorTest").apply { start() }
    private val executor = HandlerExecutor(Handler(handlerThread.looper))

    @After
    fun tearDown() {
        handlerThread.quitSafely()
        handlerThread.join(5000)
    }

    @Test
    fun execute_runsCommandOnHandlerThread() {
        val executedLatch = CountDownLatch(1)
        val executedThread = AtomicReference<Thread>()

        executor.execute {
            executedThread.set(Thread.currentThread())
            executedLatch.countDown()
        }
        shadowOf(handlerThread.looper).idle()

        assertThat(executedLatch.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(executedThread.get()).isEqualTo(handlerThread)
    }

    @Test
    fun execute_afterLooperQuit_dropsCommandWithoutThrowing() {
        val executed = AtomicBoolean(false)
        handlerThread.quit()
        handlerThread.join(5000)

        executor.execute { executed.set(true) }

        assertThat(executed.get()).isFalse()
    }
}
