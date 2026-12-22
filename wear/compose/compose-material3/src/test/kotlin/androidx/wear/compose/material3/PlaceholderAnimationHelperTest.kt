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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class PlaceholderAnimationHelperTest {

    @Test
    fun lastWriterWinsAndIgnoresNonActiveUnregister() {
        val helper = PlaceholderAnimationHelper()
        val firstCoordinator = AnimationCoordinator()
        val secondCoordinator = AnimationCoordinator()

        firstCoordinator.frameMillis.longValue = 1000L
        secondCoordinator.frameMillis.longValue = 2000L
        helper.register(firstCoordinator)
        assertEquals(1000L, helper.frameTimeMillis())

        // Unregistering a non-active coordinator leaves the active coordinator untouched.
        helper.unregister(secondCoordinator)
        assertEquals(1000L, helper.frameTimeMillis())

        // Registering a new coordinator replaces the active slot (last-writer-wins) and
        // unregistering the superseded coordinator is a no-op.
        helper.register(secondCoordinator)
        assertEquals(2000L, helper.frameTimeMillis())
        helper.unregister(firstCoordinator)
        assertEquals(2000L, helper.frameTimeMillis())

        helper.unregister(secondCoordinator)
        assertEquals(Long.MAX_VALUE, helper.frameTimeMillis())
        // Callers own AnimationCoordinator.unregister(), so helper does not mutate frameMillis.
        assertEquals(1000L, firstCoordinator.frameMillis.longValue)
        assertEquals(2000L, secondCoordinator.frameMillis.longValue)
    }

    @Test
    fun register_switchingCoordinatorMidAnimation_resetsTransition() {
        val helper = PlaceholderAnimationHelper()
        val firstCoordinator = AnimationCoordinator()
        val secondCoordinator = AnimationCoordinator()

        firstCoordinator.frameMillis.longValue = 1000L
        helper.register(firstCoordinator)
        helper.startAnimation(duration = 300L)
        assertTrue(helper.isAnimationRunning())

        // Switch while secondCoordinator.frameMillis is inside the previous [1000, 1300) window.
        secondCoordinator.frameMillis.longValue = 1100L
        helper.register(secondCoordinator)
        assertEquals(1100L, helper.frameTimeMillis())
        assertFalse(helper.isAnimationRunning())
        assertEquals(1f, helper.animationProgress(), 0f)

        helper.unregister(secondCoordinator)
    }

    @Test
    fun registerAndUnregister_sameCoordinatorMultipleUsers_preservesUntilLastAndIgnoresExtra() {
        val helper = PlaceholderAnimationHelper()
        val coordinator = AnimationCoordinator()

        coordinator.frameMillis.longValue = 1000L
        helper.register(coordinator)
        helper.register(coordinator)
        helper.startAnimation(duration = 300L)
        coordinator.frameMillis.longValue = 1150L
        assertTrue(helper.isAnimationRunning())

        // First unregister keeps the coordinator and active transition intact.
        helper.unregister(coordinator)
        assertEquals(1150L, helper.frameTimeMillis())
        assertTrue(helper.isAnimationRunning())

        // Final unregister clears the coordinator and resets the transition.
        helper.unregister(coordinator)
        assertEquals(Long.MAX_VALUE, helper.frameTimeMillis())
        coordinator.frameMillis.longValue = 1200L
        assertFalse(helper.isAnimationRunning())

        // Extra unregister after reaching 0 is a no-op and does not break subsequent registrations.
        helper.unregister(coordinator)
        helper.register(coordinator)
        assertEquals(1200L, helper.frameTimeMillis())
        assertFalse(helper.isAnimationRunning())

        helper.unregister(coordinator)
        assertEquals(Long.MAX_VALUE, helper.frameTimeMillis())
    }

    @Test
    fun startAnimation_nonPositiveDuration_throws() {
        val helper = PlaceholderAnimationHelper()
        val coordinator = AnimationCoordinator()
        coordinator.frameMillis.longValue = 1000L
        helper.register(coordinator)

        assertThrows(IllegalArgumentException::class.java) { helper.startAnimation(duration = 0L) }
        assertThrows(IllegalArgumentException::class.java) { helper.startAnimation(duration = -1L) }

        helper.unregister(coordinator)
    }

    @Test
    fun startAnimation_withoutFrameTime_doesNotStartAnimation() {
        val helper = PlaceholderAnimationHelper()
        val coordinator = AnimationCoordinator()
        helper.register(coordinator)

        helper.startAnimation(duration = 300L)
        assertFalse(helper.isAnimationRunning())
        assertEquals(1f, helper.animationProgress(), 0f)

        coordinator.frameMillis.longValue = 1000L
        helper.startAnimation(duration = 300L)
        assertTrue(helper.isAnimationRunning())

        coordinator.frameMillis.longValue = Long.MAX_VALUE
        helper.startAnimation(duration = 300L)
        // Return frameMillis inside the previous [1000, 1300) window so this asserts
        // startAnimation() itself reset the transition rather than maybeGetFrameMillis() observing
        // Long.MAX_VALUE.
        coordinator.frameMillis.longValue = 1100L
        assertFalse(helper.isAnimationRunning())

        helper.unregister(coordinator)
    }
}
