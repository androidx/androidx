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

package androidx.ink.rendering.android.view

import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalInkAnimationApi::class)
class StrokePaintAnimatorTest {
    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
    }

    @Test
    fun newlyConstructedAnimator_isInitiallyPaused() {
        val animator = StrokePaintAnimator()
        assertThat(animator.isPaused).isTrue()
    }

    @Test
    fun isPaused_returnsExpectedValue() {
        val animator = StrokePaintAnimator()
        animator.resume()
        assertThat(animator.isPaused).isFalse()
        animator.pause()
        assertThat(animator.isPaused).isTrue()
    }

    @Test
    fun advanceBy_advancesClockState() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
        animator.advanceByMillis(50)
        assertThat(animator.getClockStateMillis()).isEqualTo(50)
    }

    @Test
    fun advanceBy_takesSpeedMultiplierIntoAccount() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
        animator.speedMultiplier = 1.5f
        animator.advanceByMillis(50)
        assertThat(animator.getClockStateMillis()).isEqualTo(75)
    }

    @Test
    fun speedMultiplier_canBeZero() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
        animator.speedMultiplier = 0.0f
        animator.advanceByMillis(50)
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
    }

    @Test
    fun speedMultiplier_canBeNegative() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
        animator.speedMultiplier = -0.5f
        animator.advanceByMillis(50)
        assertThat(animator.getClockStateMillis()).isEqualTo(-25)
    }

    @Test
    fun clockState_advancesOnChoreographerCallbacks() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
        animator.resume()
        // Run the initial frame so the animator captures its baseline frame timestamp.
        advanceFrame(millis = 16L)
        advanceFrame(millis = 50L)
        assertThat(animator.getClockStateMillis()).isEqualTo(50)
    }

    @Test
    fun clockState_takesSpeedMultiplierIntoAccount() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        assertThat(animator.getClockStateMillis()).isEqualTo(0)
        animator.speedMultiplier = 1.5f
        animator.resume()
        advanceFrame(millis = 16L)
        advanceFrame(millis = 50L)
        assertThat(animator.getClockStateMillis()).isEqualTo(75)
    }

    @Test
    fun animationListener_calledOnChoreographerCallbacksUntilRemoved() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        val observedMillis = mutableListOf<Long>()
        val listener = StrokePaintAnimator.AnimationListener {
            observedMillis.add(it.getClockStateMillis())
        }
        animator.addAnimationListener(listener)
        animator.resume()
        advanceFrame(millis = 16L)

        advanceFrame(millis = 50L)
        assertThat(observedMillis).containsExactly(50L)

        animator.removeAnimationListener(listener)
        advanceFrame(millis = 50L)
        assertThat(observedMillis).containsExactly(50L)
    }

    @Test
    fun animationListener_modifyingListenersDuringCallback_doesNotThrow() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        val calls = mutableListOf<String>()
        val listener2 = StrokePaintAnimator.AnimationListener { calls.add("listener2") }
        val listener3 = StrokePaintAnimator.AnimationListener { calls.add("listener3") }
        var mutated = false
        val listener1 = StrokePaintAnimator.AnimationListener {
            calls.add("listener1")
            if (!mutated) {
                mutated = true
                animator.removeAnimationListener(listener2)
                animator.addAnimationListener(listener3)
            }
        }
        animator.addAnimationListener(listener1)
        animator.addAnimationListener(listener2)
        animator.resume()
        advanceFrame(millis = 16L)

        advanceFrame(millis = 50L)
        assertThat(calls).containsExactly("listener1", "listener2").inOrder()

        calls.clear()
        advanceFrame(millis = 50L)
        assertThat(calls).containsExactly("listener1", "listener3").inOrder()
    }

    @Test
    fun removeAnimationListener_removesMatchingListenerAndIgnoresUnknown() {
        val animator = StrokePaintAnimator()
        animator.resetClockState()
        val calls = mutableListOf<String>()
        val listener1 = StrokePaintAnimator.AnimationListener { calls.add("listener1") }
        val listener2 = StrokePaintAnimator.AnimationListener { calls.add("listener2") }
        val listener3 = StrokePaintAnimator.AnimationListener { calls.add("listener3") }
        val unknownListener = StrokePaintAnimator.AnimationListener { calls.add("unknown") }
        animator.addAnimationListener(listener1)
        animator.addAnimationListener(listener2)
        animator.addAnimationListener(listener3)
        animator.resume()
        advanceFrame(millis = 16L)

        animator.removeAnimationListener(unknownListener)
        animator.removeAnimationListener(listener2)
        advanceFrame(millis = 50L)
        assertThat(calls).containsExactly("listener1", "listener3").inOrder()

        calls.clear()
        animator.removeAnimationListener(listener1)
        advanceFrame(millis = 50L)
        assertThat(calls).containsExactly("listener3")
    }

    private fun advanceFrame(millis: Long) {
        ShadowSystemClock.advanceBy(millis, TimeUnit.MILLISECONDS)
        ShadowLooper.idleMainLooper()
    }
}
