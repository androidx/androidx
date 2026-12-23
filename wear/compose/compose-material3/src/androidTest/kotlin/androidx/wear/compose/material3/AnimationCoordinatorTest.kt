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

package androidx.wear.compose.material3

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

class AnimationCoordinatorTest {
    // v2.createComposeRule() uses StandardTestDispatcher, which is required for the pulse race
    // tests so LaunchedEffect execution is deferred until setContent runs waitForIdle()/
    // runCurrent() — after the sibling DisposableEffect mutates running during applyChanges().
    // Under an unconfined dispatcher, LaunchedEffect would run eagerly before DisposableEffect and
    // both regression tests would pass even without the fix.
    @get:Rule val rule = createComposeRule()

    private val coordinator = AnimationCoordinator()

    @Test
    fun looper_runningPulsesFalseTrueFalseBeforeRecomposition_doesNotWedge() {
        // Looper() composes while running == false, a child registers during applyChanges before
        // recomposition (setting running = true), and then unregisters before Looper() recomposes
        // (setting running = false again).
        var isRegistered = false
        rule.mainClock.autoAdvance = false
        rule.setContent {
            coordinator.Looper()
            DisposableEffect(Unit) {
                coordinator.register()
                isRegistered = true
                onDispose {}
            }
        }

        // Unregister before Looper() recomposes so running returns to false.
        rule.runOnUiThread {
            assertThat(isRegistered).isTrue()
            coordinator.unregister()
        }

        // Advance several frames: Looper() must remain idle with frameMillis == Long.MAX_VALUE
        // rather than wedging in an infinite frame loop.
        repeat(5) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread {
                assertWithMessage("frame $it")
                    .that(coordinator.frameMillis.longValue)
                    .isEqualTo(Long.MAX_VALUE)
            }
        }
    }

    @Test
    fun looper_runningPulsesTrueFalseTrueBeforeRecomposition_doesNotStall() {
        // Symmetric stall variant: Looper() composes while running == true, a child unregisters
        // during applyChanges before the effect body is first dispatched (setting running = false),
        // and then registers again before Looper() recomposes (setting running = true again).
        var isUnregistered = false
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { coordinator.register() }
        rule.setContent {
            coordinator.Looper()
            DisposableEffect(Unit) {
                coordinator.unregister()
                isUnregistered = true
                onDispose {}
            }
        }

        // Register again before Looper() recomposes so running returns to true,
        // advance frames, and verify Looper() produces a first tick rather than stalling
        rule.runOnUiThread {
            assertThat(isUnregistered).isTrue()
            coordinator.register()
        }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        var firstTick = 0L
        rule.runOnUiThread {
            firstTick = coordinator.frameMillis.longValue
            assertThat(firstTick).isNotEqualTo(Long.MAX_VALUE)
        }

        // Advance another frame and verify Looper() keeps ticking
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            val secondTick = coordinator.frameMillis.longValue
            assertThat(secondTick).isGreaterThan(firstTick)
            assertThat(secondTick).isLessThan(Long.MAX_VALUE)
        }
    }

    @Test
    fun looper_registerAndUnregister_ticksAndResetsFrameMillis() {
        rule.mainClock.autoAdvance = false
        rule.setContent { coordinator.Looper() }

        // Advance frames while unregistered and verify frameMillis remains MAX_VALUE
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.runOnUiThread {
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }

        // Register coordinator, advance frames, and verify first tick is recorded
        rule.runOnUiThread { coordinator.register() }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        var firstTick = 0L
        rule.runOnUiThread {
            firstTick = coordinator.frameMillis.longValue
            assertThat(firstTick).isNotEqualTo(Long.MAX_VALUE)
        }

        // Advance another frame and verify frameMillis continues advancing
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            val secondTick = coordinator.frameMillis.longValue
            assertThat(secondTick).isGreaterThan(firstTick)
            assertThat(secondTick).isLessThan(Long.MAX_VALUE)
        }

        // Unregister coordinator, advance frames, and verify frameMillis resets
        rule.runOnUiThread { coordinator.unregister() }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.runOnUiThread {
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
    }

    @Test
    fun looper_leavesCompositionWhileRunning_resetsFrameMillis() {
        var showLooper by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { coordinator.register() }
        rule.setContent {
            if (showLooper) {
                coordinator.Looper()
            }
        }

        // Verify Looper is ticking before removing it from composition
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.runOnUiThread {
            assertThat(coordinator.frameMillis.longValue).isNotEqualTo(Long.MAX_VALUE)
            showLooper = false
        }

        // Advance a frame and verify frameMillis resets to MAX_VALUE
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
    }

    @Test
    fun animationCoordinator_unregisterLastUser_resetsFrameMillisToMaxValue() {
        rule.runOnUiThread {
            coordinator.register()
            coordinator.register()
            coordinator.frameMillis.longValue = 1234L

            // Unregister one user and verify frameMillis is preserved while another remains
            coordinator.unregister()
            assertThat(coordinator.frameMillis.longValue).isEqualTo(1234L)

            // Unregister the last user and verify frameMillis resets to MAX_VALUE
            coordinator.unregister()
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)

            // Extra unregister calls must fail fast without corrupting subsequent registrations.
            assertThrows(IllegalStateException::class.java) { coordinator.unregister() }

            // Re-register two users with a new frame timestamp
            coordinator.register()
            coordinator.register()
            coordinator.frameMillis.longValue = 5678L

            // Unregister one user and verify frameMillis is preserved
            coordinator.unregister()
            assertThat(coordinator.frameMillis.longValue).isEqualTo(5678L)

            // Unregister the last user and verify frameMillis resets to MAX_VALUE
            coordinator.unregister()
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
    }
}
