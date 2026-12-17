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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AnimationCoordinatorTest {
    // v2.createComposeRule() uses StandardTestDispatcher, which is required for the pulse race
    // tests so LaunchedEffect execution is deferred until setContent runs waitForIdle()/
    // runCurrent() — after the sibling DisposableEffect mutates running during applyChanges().
    // Under an unconfined dispatcher, LaunchedEffect would run eagerly before DisposableEffect and
    // both regression tests would pass even without the fix.
    @get:Rule val rule = createComposeRule()

    private var activeRegistrations = 0

    @Before
    fun setUp() {
        rule.runOnUiThread { AnimationCoordinator.frameMillis.longValue = Long.MAX_VALUE }
    }

    @After
    fun tearDown() {
        rule.runOnUiThread {
            while (activeRegistrations > 0) {
                unregisterCoordinator()
            }
            AnimationCoordinator.frameMillis.longValue = Long.MAX_VALUE
        }
    }

    @Test
    fun looper_runningPulsesFalseTrueFalseBeforeRecomposition_doesNotWedge() {
        // Looper() composes while running == false, a child registers during applyChanges before
        // recomposition (setting running = true), and then unregisters before Looper() recomposes
        // (setting running = false again).
        var isRegistered = false
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AnimationCoordinator.Looper()
            DisposableEffect(Unit) {
                registerCoordinator()
                isRegistered = true
                onDispose {}
            }
        }

        // Unregister before Looper() recomposes so running returns to false.
        rule.runOnUiThread {
            assertThat(isRegistered).isTrue()
            unregisterCoordinator()
        }

        // Advance several frames: Looper() must remain idle with frameMillis == Long.MAX_VALUE
        // rather than wedging in an infinite frame loop.
        repeat(5) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread {
                assertWithMessage("frame $it")
                    .that(AnimationCoordinator.frameMillis.longValue)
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
        rule.runOnUiThread { registerCoordinator() }
        rule.setContent {
            AnimationCoordinator.Looper()
            DisposableEffect(Unit) {
                unregisterCoordinator()
                isUnregistered = true
                onDispose {}
            }
        }

        // Register again before Looper() recomposes so running returns to true.
        rule.runOnUiThread {
            assertThat(isUnregistered).isTrue()
            registerCoordinator()
        }

        // Advance several frames: Looper() must keep ticking rather than stalling permanently.
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        var firstTick = 0L
        rule.runOnUiThread {
            firstTick = AnimationCoordinator.frameMillis.longValue
            assertThat(firstTick).isNotEqualTo(Long.MAX_VALUE)
        }

        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            val secondTick = AnimationCoordinator.frameMillis.longValue
            assertThat(secondTick).isGreaterThan(firstTick)
            assertThat(secondTick).isLessThan(Long.MAX_VALUE)
        }
    }

    @Test
    fun looper_registerAndUnregister_ticksAndResetsFrameMillis() {
        rule.mainClock.autoAdvance = false
        rule.setContent { AnimationCoordinator.Looper() }

        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.runOnUiThread {
            assertThat(AnimationCoordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }

        rule.runOnUiThread { registerCoordinator() }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        var firstTick = 0L
        rule.runOnUiThread {
            firstTick = AnimationCoordinator.frameMillis.longValue
            assertThat(firstTick).isNotEqualTo(Long.MAX_VALUE)
        }

        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            val secondTick = AnimationCoordinator.frameMillis.longValue
            assertThat(secondTick).isGreaterThan(firstTick)
            assertThat(secondTick).isLessThan(Long.MAX_VALUE)
        }

        rule.runOnUiThread { unregisterCoordinator() }
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.runOnUiThread {
            assertThat(AnimationCoordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
    }

    private fun registerCoordinator() {
        AnimationCoordinator.register()
        activeRegistrations++
    }

    private fun unregisterCoordinator() {
        check(activeRegistrations > 0) {
            "unregisterCoordinator() called with no active registration"
        }
        AnimationCoordinator.unregister()
        activeRegistrations--
    }
}
