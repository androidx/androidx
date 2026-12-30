/*
 * Copyright 2023 The Android Open Source Project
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

import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadingTest {
    private val threads = FakeThreads.fromDispatcher(Dispatchers.IO)

    @Test
    fun runBlockingCheckedThrowsOnTimeout() = runTest {
        val latch = CountDownLatch(1)
        try {
            assertThrows<IllegalStateException> {
                threads.runBlockingChecked(50.milliseconds) {
                    // Simulate a long call that should time out.
                    latch.await(10, TimeUnit.SECONDS)
                }
            }
        } finally {
            latch.countDown()
        }
    }

    @Test
    fun runBlockingCheckedDoesNotThrowWhenNotTimedOut() = runTest {
        val result = threads.runBlockingChecked(10.seconds) { true }
        assertThat(result).isTrue()
    }

    @Test
    fun runBlockingCheckedOrNullReturnsNullOnTimeout() = runTest {
        val latch = CountDownLatch(1)
        val result =
            try {
                threads.runBlockingCheckedOrNull(50.milliseconds) {
                    // Simulate a long call that should time out.
                    latch.await(10, TimeUnit.SECONDS)
                }
            } finally {
                latch.countDown()
            }
        assertThat(result).isNull()
    }

    @Test
    fun runBlockingCheckedOrNullReturnsNonNullWhenNotTimeout() = runTest {
        val result = threads.runBlockingCheckedOrNull(10.seconds) { true }
        assertThat(result).isTrue()
    }
}
