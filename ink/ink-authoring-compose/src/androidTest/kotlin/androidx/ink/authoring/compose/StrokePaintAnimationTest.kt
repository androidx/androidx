/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.authoring.compose

import android.os.Looper
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
@OptIn(ExperimentalInkAnimationApi::class)
class StrokePaintAnimationTest {

    @Test
    fun clockState_defaultParams_startsAtZeroAndAdvancesAcrossFrames() = runOnMainThread {
        ClockTestHarness().use { harness ->
            lateinit var clockState: State<Long>
            harness.setContent { clockState = strokePaintAnimatorClockStateMillisAsState() }

            assertThat(clockState.value).isEqualTo(0L)

            // First frame establishes the baseline timestamp without advancing the clock.
            harness.sendFrame(frameTimeMillis = 1_000L)
            assertThat(clockState.value).isEqualTo(0L)

            harness.sendFrame(frameTimeMillis = 1_050L)
            assertThat(clockState.value).isEqualTo(50L)

            harness.sendFrame(frameTimeMillis = 1_125L)
            assertThat(clockState.value).isEqualTo(125L)
        }
    }

    @Test
    fun clockState_recomposition_remembersClockStateAcrossRecompositions() = runOnMainThread {
        ClockTestHarness().use { harness ->
            var unrelatedTrigger by mutableIntStateOf(0)
            var compositionCount = 0
            lateinit var initialClockState: State<Long>
            lateinit var latestClockState: State<Long>

            harness.setContent {
                assertThat(unrelatedTrigger).isAtLeast(0)
                compositionCount++
                val state = strokePaintAnimatorClockStateMillisAsState()
                if (compositionCount == 1) {
                    initialClockState = state
                }
                latestClockState = state
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_050L)
            assertThat(latestClockState.value).isEqualTo(50L)

            unrelatedTrigger = 1
            harness.flushRecomposition()

            harness.sendFrame(frameTimeMillis = 1_080L)

            assertThat(compositionCount).isEqualTo(2)
            assertThat(latestClockState).isSameInstanceAs(initialClockState)
            assertThat(latestClockState.value).isEqualTo(80L) // 50 + 30
        }
    }

    @Test
    fun clockState_initiallyPaused_doesNotAdvance() = runOnMainThread {
        ClockTestHarness().use { harness ->
            lateinit var clockState: State<Long>
            harness.setContent {
                clockState = strokePaintAnimatorClockStateMillisAsState(isPaused = true)
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_500L)
            harness.sendFrame(frameTimeMillis = 2_000L)

            assertThat(clockState.value).isEqualTo(0L)
        }
    }

    @Test
    fun clockState_pauseAndResume_preservesElapsedTimeWithoutJumping() = runOnMainThread {
        ClockTestHarness().use { harness ->
            var isPaused by mutableStateOf(false)
            lateinit var clockState: State<Long>
            harness.setContent {
                clockState = strokePaintAnimatorClockStateMillisAsState(isPaused = isPaused)
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_050L)
            assertThat(clockState.value).isEqualTo(50L)

            isPaused = true
            harness.flushRecomposition()

            harness.sendFrame(frameTimeMillis = 1_500L)
            harness.sendFrame(frameTimeMillis = 2_000L)
            assertThat(clockState.value).isEqualTo(50L)

            isPaused = false
            harness.flushRecomposition()

            // First frame after resume re-anchors the frame timestamp without jumping over paused
            // time.
            harness.sendFrame(frameTimeMillis = 3_000L)
            assertThat(clockState.value).isEqualTo(50L)

            harness.sendFrame(frameTimeMillis = 3_040L)
            assertThat(clockState.value).isEqualTo(90L) // 50 + 40
        }
    }

    @Test
    fun clockState_speedMultiplierZero_pausesAndResumesWithoutJumping() = runOnMainThread {
        ClockTestHarness().use { harness ->
            var speedMultiplier by mutableFloatStateOf(1.0f)
            lateinit var clockState: State<Long>
            harness.setContent {
                clockState =
                    strokePaintAnimatorClockStateMillisAsState(speedMultiplier = speedMultiplier)
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_050L)
            assertThat(clockState.value).isEqualTo(50L)

            speedMultiplier = 0.0f
            harness.flushRecomposition()

            harness.sendFrame(frameTimeMillis = 2_000L)
            harness.sendFrame(frameTimeMillis = 3_000L)
            assertThat(clockState.value).isEqualTo(50L)

            speedMultiplier = 1.0f
            harness.flushRecomposition()

            harness.sendFrame(frameTimeMillis = 4_000L)
            assertThat(clockState.value).isEqualTo(50L)

            harness.sendFrame(frameTimeMillis = 4_025L)
            assertThat(clockState.value).isEqualTo(75L) // 50 + 25
        }
    }

    @Test
    fun clockState_speedMultiplierNegativeZero_pausesClock() = runOnMainThread {
        ClockTestHarness().use { harness ->
            lateinit var clockState: State<Long>
            harness.setContent {
                clockState = strokePaintAnimatorClockStateMillisAsState(speedMultiplier = -0.0f)
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_100L)
            harness.sendFrame(frameTimeMillis = 1_200L)

            assertThat(clockState.value).isEqualTo(0L)
        }
    }

    @Test
    fun clockState_speedMultiplierGreaterThanOne_advancesFaster() = runOnMainThread {
        ClockTestHarness().use { harness ->
            lateinit var clockState: State<Long>
            harness.setContent {
                clockState = strokePaintAnimatorClockStateMillisAsState(speedMultiplier = 2.5f)
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_040L)

            assertThat(clockState.value).isEqualTo(100L) // 40 * 2.5
        }
    }

    @Test
    fun clockState_speedMultiplierBetweenZeroAndOne_advancesSlowerWithoutLosingSubMillis() =
        runOnMainThread {
            ClockTestHarness().use { harness ->
                lateinit var clockState: State<Long>
                harness.setContent {
                    clockState = strokePaintAnimatorClockStateMillisAsState(speedMultiplier = 0.05f)
                }

                harness.sendFrame(frameTimeMillis = 1_000L)
                // 10ms * 0.05 = 0.5ms -> truncated to 0ms, but nanoseconds are retained.
                harness.sendFrame(frameTimeMillis = 1_010L)
                assertThat(clockState.value).isEqualTo(0L)

                // +10ms * 0.05 = +0.5ms -> 1.0ms total.
                harness.sendFrame(frameTimeMillis = 1_020L)
                assertThat(clockState.value).isEqualTo(1L)

                // +20ms * 0.05 = +1.0ms -> 2.0ms total.
                harness.sendFrame(frameTimeMillis = 1_040L)
                assertThat(clockState.value).isEqualTo(2L)
            }
        }

    @Test
    fun clockState_speedMultiplierNegative_movesBackward() = runOnMainThread {
        ClockTestHarness().use { harness ->
            lateinit var clockState: State<Long>
            harness.setContent {
                clockState = strokePaintAnimatorClockStateMillisAsState(speedMultiplier = -0.5f)
            }

            harness.sendFrame(frameTimeMillis = 1_000L)
            harness.sendFrame(frameTimeMillis = 1_050L)

            assertThat(clockState.value).isEqualTo(-25L) // 50 * -0.5
        }
    }

    @Test
    fun clockState_speedMultiplierChangedWhileRunning_continuesWithoutSkippingFrame() =
        runOnMainThread {
            ClockTestHarness().use { harness ->
                var speedMultiplier by mutableFloatStateOf(1.0f)
                lateinit var clockState: State<Long>
                harness.setContent {
                    clockState =
                        strokePaintAnimatorClockStateMillisAsState(
                            speedMultiplier = speedMultiplier
                        )
                }

                harness.sendFrame(frameTimeMillis = 1_000L)
                harness.sendFrame(frameTimeMillis = 1_050L)
                assertThat(clockState.value).isEqualTo(50L)

                speedMultiplier = 2.0f
                harness.flushRecomposition()

                harness.sendFrame(frameTimeMillis = 1_080L)
                assertThat(clockState.value).isEqualTo(110L) // 50 + (30 * 2.0)
            }
        }

    @Test
    fun clockState_nanSpeedMultiplier_throwsIllegalArgumentException() = runOnMainThread {
        ClockTestHarness().use { harness ->
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    harness.setContent {
                        assertThat(
                                strokePaintAnimatorClockStateMillisAsState(
                                    speedMultiplier = Float.NaN
                                )
                            )
                            .isNotNull()
                    }
                }
            assertThat(exception).hasMessageThat().contains("speedMultiplier")
        }
    }

    @Test
    fun clockState_positiveInfinitySpeedMultiplier_throwsIllegalArgumentException() =
        runOnMainThread {
            ClockTestHarness().use { harness ->
                val exception =
                    assertFailsWith<IllegalArgumentException> {
                        harness.setContent {
                            assertThat(
                                    strokePaintAnimatorClockStateMillisAsState(
                                        speedMultiplier = Float.POSITIVE_INFINITY
                                    )
                                )
                                .isNotNull()
                        }
                    }
                assertThat(exception).hasMessageThat().contains("speedMultiplier")
            }
        }

    @Test
    fun clockState_negativeInfinitySpeedMultiplier_throwsIllegalArgumentException() =
        runOnMainThread {
            ClockTestHarness().use { harness ->
                val exception =
                    assertFailsWith<IllegalArgumentException> {
                        harness.setContent {
                            assertThat(
                                    strokePaintAnimatorClockStateMillisAsState(
                                        speedMultiplier = Float.NEGATIVE_INFINITY
                                    )
                                )
                                .isNotNull()
                        }
                    }
                assertThat(exception).hasMessageThat().contains("speedMultiplier")
            }
        }

    @Test
    fun clockState_mainThreadRead_isObservedByComposeSnapshotAndTriggersRecomposition() =
        runOnMainThread {
            ClockTestHarness().use { harness ->
                val observedValues = mutableListOf<Long>()
                lateinit var clockState: State<Long>
                harness.setContent {
                    clockState = strokePaintAnimatorClockStateMillisAsState()
                    observedValues.add(clockState.value)
                }

                val snapshotReads = mutableListOf<Any>()
                val mainThreadRead =
                    Snapshot.observe(readObserver = { snapshotReads.add(it) }) { clockState.value }

                harness.sendFrame(frameTimeMillis = 1_000L)
                harness.flushRecomposition()
                harness.sendFrame(frameTimeMillis = 1_050L)
                harness.flushRecomposition()

                assertThat(mainThreadRead).isEqualTo(0L)
                assertThat(snapshotReads).isNotEmpty()
                assertThat(observedValues).containsExactly(0L, 50L).inOrder()
            }
        }

    @Test
    fun clockState_backgroundThreadRead_returnsUpdatedValueWithoutTouchingSnapshotState() =
        runOnMainThread {
            val executor = Executors.newSingleThreadExecutor()
            try {
                ClockTestHarness().use { harness ->
                    lateinit var clockState: State<Long>
                    harness.setContent { clockState = strokePaintAnimatorClockStateMillisAsState() }
                    val animationClock = StrokePaintAnimationClock { clockState.value }

                    harness.sendFrame(frameTimeMillis = 1_000L)
                    harness.sendFrame(frameTimeMillis = 1_050L)

                    val (firstBackgroundRead, firstSnapshotReads) =
                        executor
                            .submit<Pair<Long, List<Any>>> {
                                val reads = mutableListOf<Any>()
                                val value =
                                    Snapshot.observe(readObserver = { reads.add(it) }) {
                                        animationClock.getClockStateMillis()
                                    }
                                value to reads
                            }
                            .get(5, TimeUnit.SECONDS)

                    harness.sendFrame(frameTimeMillis = 1_125L)

                    val secondBackgroundRead =
                        executor
                            .submit<Long> { animationClock.getClockStateMillis() }
                            .get(5, TimeUnit.SECONDS)

                    assertThat(firstBackgroundRead).isEqualTo(50L)
                    assertThat(firstSnapshotReads).isEmpty()
                    assertThat(secondBackgroundRead).isEqualTo(125L)
                }
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun clockState_concurrentBackgroundReadsDuringFrameUpdates_areMonotonicAndRaceFree() =
        runOnMainThread {
            val executor = Executors.newSingleThreadExecutor()
            try {
                ClockTestHarness().use { harness ->
                    lateinit var clockState: State<Long>
                    harness.setContent { clockState = strokePaintAnimatorClockStateMillisAsState() }
                    val animationClock = StrokePaintAnimationClock { clockState.value }

                    // Advance by 5,000,000ms per frame over 2,000 frames (reaching 10,000,000,000ms
                    // > 2^32)
                    // so updates cross 32-bit word boundaries while staying well below
                    // Long.MAX_VALUE nanos.
                    val stepMillis = 5_000_000L
                    val frameCount = 2_000
                    val maxExpectedMillis = stepMillis * frameCount
                    val readerStarted = CountDownLatch(1)
                    val updatesComplete = AtomicBoolean(false)

                    val readerFuture =
                        executor.submit<Long> {
                            readerStarted.countDown()
                            var previous = 0L
                            var readCount = 0L
                            while (!updatesComplete.get()) {
                                val current = animationClock.getClockStateMillis()
                                assertThat(current).isAtLeast(previous)
                                assertThat(current).isAtMost(maxExpectedMillis)
                                assertThat(current % stepMillis).isEqualTo(0L)
                                previous = current
                                readCount++
                            }
                            readCount
                        }

                    assertThat(readerStarted.await(5, TimeUnit.SECONDS)).isTrue()

                    var frameTimeMillis = 1_000L
                    harness.sendFrame(frameTimeMillis = frameTimeMillis)
                    repeat(frameCount) {
                        frameTimeMillis += stepMillis
                        harness.sendFrame(frameTimeMillis = frameTimeMillis)
                    }
                    updatesComplete.set(true)

                    val totalReads = readerFuture.get(5, TimeUnit.SECONDS)
                    val finalBackgroundRead =
                        executor
                            .submit<Long> { animationClock.getClockStateMillis() }
                            .get(5, TimeUnit.SECONDS)

                    assertThat(totalReads).isGreaterThan(0L)
                    assertThat(finalBackgroundRead).isEqualTo(maxExpectedMillis)
                    assertThat(clockState.value).isEqualTo(maxExpectedMillis)
                }
            } finally {
                executor.shutdownNow()
            }
        }

    /**
     * Runs [block] on the Android main thread, executing directly when already on the main thread
     * (e.g. local Robolectric tests) or via [InstrumentationRegistry] on instrumented devices.
     */
    private fun <T> runOnMainThread(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return block()
        }
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /**
     * Minimal Compose harness backed by [BroadcastFrameClock] and [Dispatchers.Main.immediate] so
     * frame timestamps and recompositions advance synchronously and deterministically on the main
     * thread.
     */
    private class ClockTestHarness : Closeable {
        private val frameClock = BroadcastFrameClock()
        private val scope = CoroutineScope(Job() + Dispatchers.Main.immediate + frameClock)
        private val recomposer = Recomposer(scope.coroutineContext)
        private val composition = Composition(NoOpApplier(), recomposer)
        private var lastFrameTimeNanos: Long = 0L

        init {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
        }

        fun setContent(content: @Composable () -> Unit) {
            composition.setContent(content)
        }

        fun sendFrame(frameTimeMillis: Long) {
            lastFrameTimeNanos = frameTimeMillis * NANOS_PER_MILLI
            frameClock.sendFrame(lastFrameTimeNanos)
            Snapshot.sendApplyNotifications()
        }

        fun flushRecomposition() {
            Snapshot.sendApplyNotifications()
            frameClock.sendFrame(lastFrameTimeNanos)
            Snapshot.sendApplyNotifications()
        }

        override fun close() {
            composition.dispose()
            recomposer.cancel()
            scope.cancel()
        }
    }

    private class NoOpApplier : AbstractApplier<Unit>(Unit) {
        override fun onClear() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}
    }

    private companion object {
        const val NANOS_PER_MILLI: Long = 1_000_000L
    }
}
