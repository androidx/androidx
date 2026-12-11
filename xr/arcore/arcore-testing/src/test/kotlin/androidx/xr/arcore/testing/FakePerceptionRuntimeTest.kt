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

@file:Suppress("DEPRECATION")

package androidx.xr.arcore.testing

import androidx.kruth.assertThat
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FakePerceptionRuntimeTest {

    private lateinit var underTest: FakePerceptionRuntime

    @Before
    fun setUp() {
        underTest = FakePerceptionRuntime(FakePerceptionManager())
    }

    @Test
    fun prepareForUpdate_whenCoroutineCancelledAfterPause_throwsCancellationException() = runTest {
        underTest.initialize()
        underTest.resume()
        underTest.pause()
        var caughtCancellation: CancellationException? = null

        val canceledJob = launch {
            cancel()
            try {
                underTest.prepareForUpdate()
            } catch (e: CancellationException) {
                caughtCancellation = e
            }
        }
        canceledJob.join()

        assertThat(caughtCancellation).isNotNull()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun prepareForUpdate_whenCoroutineCancelled_throwsWithoutConsumingPermit() = runTest {
        underTest.initialize()
        underTest.resume()
        var caughtCancellation: CancellationException? = null
        var followUpCompleted = false

        val canceledJob = launch {
            cancel()
            try {
                underTest.prepareForUpdate()
            } catch (e: CancellationException) {
                caughtCancellation = e
            }
        }
        canceledJob.join()
        launch {
            underTest.prepareForUpdate()
            followUpCompleted = true
        }
        runCurrent()

        assertThat(caughtCancellation).isNotNull()
        assertThat(followUpCompleted).isTrue()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun prepareForUpdate_suspendsSecondCallUntilAllowed() = runTest {
        underTest.initialize()
        underTest.resume()
        underTest.prepareForUpdate()
        var secondPrepareCompleted = false

        val secondPrepareJob = launch {
            underTest.prepareForUpdate()
            secondPrepareCompleted = true
        }
        runCurrent()
        val completedBeforeAllow = secondPrepareCompleted
        underTest.allowOneMoreCallToUpdate()
        secondPrepareJob.join()

        assertThat(completedBeforeAllow).isFalse()
        assertThat(secondPrepareCompleted).isTrue()
    }

    @Test
    fun update_onRepeatedCalls_returnsUpdatedTimeMarkWithoutBlocking() = runTest {
        val testDuration = 5.seconds
        underTest.initialize()
        underTest.resume()
        underTest.prepareForUpdate()
        val firstTimeMark = underTest.update()

        underTest.timeSource += testDuration
        val secondTimeMark = underTest.update()

        assertThat(secondTimeMark - firstTimeMark).isEqualTo(testDuration)
    }

    @Test
    fun allowOneMoreCallToUpdate_beforePrepareForUpdate_throwsIllegalStateException() {
        underTest.initialize()
        underTest.resume()

        assertFailsWith<IllegalStateException> { underTest.allowOneMoreCallToUpdate() }
    }
}
