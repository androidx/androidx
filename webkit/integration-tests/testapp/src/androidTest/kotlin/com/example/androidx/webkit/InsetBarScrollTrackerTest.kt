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

package com.example.androidx.webkit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.example.androidx.webkit.InsetBarScrollTracker.BarChange
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [InsetBarScrollTracker], with a bar that moves as the one of [InsetActivity] does: for
 * 200 ms, and a move the other way replaces the one in progress.
 */
@RunWith(AndroidJUnit4::class)
@SmallTest
class InsetBarScrollTrackerTest {
    private var now = 10_000L
    private val tracker =
        InsetBarScrollTracker(
            barHeight = BAR_HEIGHT,
            scrollThreshold = 24,
            dragDirectionSlop = 4f,
            uptimeMillis = { now },
        )

    private var scrollY = 0
    private var fingerY = 1_000f
    private var barShown = true
    private var barMoveEnd: Long? = null

    @Test
    fun testUserScrollPastBarHeightHidesBar() {
        tracker.onTouchDown(fingerY)
        dragPageTo(300)

        assertFalse(barShown)
    }

    @Test
    fun testPageScrollWithoutTouchKeepsBar() {
        scrollPageTo(1_000)

        assertTrue(barShown)
    }

    @Test
    fun testUserScrollWithinBarHeightOfPageTopKeepsBar() {
        // Past the scroll threshold, but hiding the bar here would scroll the page back to its top.
        tracker.onTouchDown(fingerY)
        dragPageTo(BAR_HEIGHT)

        assertTrue(barShown)

        dragPageTo(BAR_HEIGHT + 1)

        assertFalse(barShown)
    }

    @Test
    fun testPageAtTopWhileBarHidesShowsBar() {
        tracker.onTouchDown(fingerY)
        dragPageTo(300)
        advanceBy(100)

        dragPageTo(0)

        assertTrue(barShown)
    }

    @Test
    fun testPageAtTopWhileBarSettlesShowsBar() {
        hideBarByDraggingPageTo(300)

        tracker.onTouchDown(fingerY)
        dragPageTo(0)

        assertTrue(barShown)
    }

    @Test
    fun testPageAtTopWithoutUserScrollShowsBar() {
        hideBarByDraggingPageTo(500)
        advanceBy(1_000)

        // Such as a page that scrolls itself back to its top.
        scrollPageTo(0)

        assertTrue(barShown)
    }

    @Test
    fun testFlingThatOutlastsBarSettlingShowsBar() {
        hideBarByDraggingPageTo(1_000)

        // A flick, whose fling still scrolls the page up once the bar has settled.
        tracker.onTouchDown(fingerY)
        dragPageTo(scrollY - 10)
        tracker.onTouchUp()
        repeat(5) {
            advanceBy(100)
            scrollPageTo(scrollY - 100)
        }

        assertTrue(barShown)
    }

    @Test
    fun testFingerJitterBeforeReleaseDoesNotTurnFlingAround() {
        hideBarByDraggingPageTo(1_000)
        advanceBy(1_000)

        tracker.onTouchDown(fingerY)
        dragPageTo(scrollY - 10)
        // The finger rolls back as it lifts, by less than the drag direction slop.
        fingerY -= 2f
        tracker.onTouchMove(fingerY)
        tracker.onTouchUp()
        advanceBy(50)
        scrollPageTo(scrollY - 90)

        assertTrue(barShown)
    }

    @Test
    fun testManualHideNearTopDoesNotBounceBack() {
        manuallyHideBarNearTop()

        advanceBy(100)
        scrollPageTo(0)

        assertFalse(barShown)
    }

    @Test
    fun testManualHideNearTopDoesNotBounceBackWhileSettling() {
        manuallyHideBarNearTop()

        advanceBy(250)
        scrollPageTo(0)

        assertFalse(barShown)
    }

    @Test
    fun testManualHideNearTopIgnoresTouch() {
        manuallyHideBarNearTop()

        advanceBy(100)
        tracker.onTouchDown(fingerY)
        scrollPageTo(0)

        assertFalse(barShown)
    }

    @Test
    fun testManualHideNearTopIgnoresDownwardDrag() {
        manuallyHideBarNearTop()

        advanceBy(100)
        tracker.onTouchDown(fingerY)
        // Finger moving up drags the page down (dragDirection > 0).
        tracker.onTouchMove(fingerY - 20f)
        scrollPageTo(0)

        assertFalse(barShown)
    }

    @Test
    fun testHorizontalScrollAtTopKeepsBarHidden() {
        moveBar(shown = false, ignoreAutoShowAtTop = true)
        assertFalse(barShown)
        advanceBy(1_000)

        // Horizontal scrolling keeps scrollY at 0 (dy == 0).
        scrollPageTo(0)

        assertFalse(barShown)
    }

    @Test
    fun testManualHideStillShowsWhenUserDragsToTop() {
        scrollPageTo(500)
        assertTrue(barShown)

        moveBar(shown = false, ignoreAutoShowAtTop = true)
        assertFalse(barShown)
        advanceBy(100)
        tracker.onTouchDown(fingerY)
        dragPageTo(0)

        assertTrue(barShown)
    }

    @Test
    fun testPageScrollToTopDuringScrollHideShowsBar() {
        hideBarByDraggingPageTo(500)
        advanceBy(100)

        scrollPageTo(0)

        assertTrue(barShown)
    }

    private fun manuallyHideBarNearTop() {
        tracker.onTouchDown(fingerY)
        dragPageTo(BAR_HEIGHT / 2)
        tracker.onTouchUp()
        assertTrue(barShown)

        // Tap the hide button (including slight finger jitter within button bounds).
        tracker.onTouchDown(10f)
        tracker.onTouchMove(15f)
        tracker.onTouchUp()
        moveBar(shown = false, ignoreAutoShowAtTop = true)
        assertFalse(barShown)
    }

    /** Lets [millis] pass, in which the bar comes to rest if its time is up. */
    private fun advanceBy(millis: Long) {
        val until = now + millis
        val end = barMoveEnd
        if (end != null && end <= until) {
            now = end
            barMoveEnd = null
            tracker.onBarMoveEnded()
        }
        now = until
    }

    /**
     * Hides the bar with a drag of the page to [toScrollY], which WebView scrolls back by the
     * height of the bar. Returns once the bar is hidden, while it still settles.
     */
    private fun hideBarByDraggingPageTo(toScrollY: Int) {
        tracker.onTouchDown(fingerY)
        dragPageTo(toScrollY)
        tracker.onTouchUp()
        advanceBy(100)
        scrollPageTo(toScrollY - BAR_HEIGHT)
        advanceBy(150)
        assertFalse(barShown)
    }

    /** Scrolls the page to [toScrollY] with the finger that is down. */
    private fun dragPageTo(toScrollY: Int) {
        // A finger that moves up scrolls the page down.
        fingerY -= toScrollY - scrollY
        tracker.onTouchMove(fingerY)
        scrollPageTo(toScrollY)
    }

    /** Scrolls the page to [toScrollY], as a fling or WebView does, and moves the bar as asked. */
    private fun scrollPageTo(toScrollY: Int) {
        val dy = toScrollY - scrollY
        scrollY = toScrollY
        when (tracker.onPageScrolled(toScrollY, dy)) {
            BarChange.SHOW -> moveBar(shown = true)
            BarChange.HIDE -> moveBar(shown = false)
            BarChange.NONE -> {}
        }
    }

    private fun moveBar(shown: Boolean, ignoreAutoShowAtTop: Boolean = false) {
        if (shown == barShown) return
        barShown = shown
        if (barMoveEnd != null) tracker.onBarMoveEnded()
        tracker.onBarMoveStarted(ignoreAutoShowAtTop)
        barMoveEnd = now + BAR_MOVE_MS
    }

    private companion object {
        const val BAR_HEIGHT = 200
        const val BAR_MOVE_MS = 200L
    }
}
