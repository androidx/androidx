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

import kotlin.math.abs

/**
 * Decides when the bar of [InsetActivity] hides and shows as the page scrolls.
 *
 * Only the scrolls of the user's finger, and of the fling after it, hide the bar or show it
 * part-way down the page. WebView scrolls a scrolled page by as much as the bar moves, so that the
 * page stays put on screen. Hiding the bar within its own height of the top of the page would
 * therefore scroll the page back to its top, so the bar stays shown there, and it shows again once
 * the page reaches its top (unless a manual hide is settling).
 */
internal class InsetBarScrollTracker(
    private val barHeight: Int,
    private val scrollThreshold: Int,
    private val dragDirectionSlop: Float,
    private val uptimeMillis: () -> Long,
) {
    /** What a scroll of the page asks of the bar. */
    enum class BarChange {
        NONE,
        SHOW,
        HIDE,
    }

    private var barMoving = false
    private var ignoreAutoShowAtTop = false
    private var scrolledSinceRest = 0
    private var ignoreScrollUntil = 0L

    private var touching = false
    private var lastTouchY = 0f
    private var dragDirection = 0
    private var lastUserScroll = 0L

    fun onTouchDown(y: Float) {
        touching = true
        lastTouchY = y
        dragDirection = 0
    }

    fun onTouchMove(y: Float) {
        val moveY = y - lastTouchY
        // A smaller move, such as a finger's jitter as it lifts, does not turn the drag around.
        if (abs(moveY) >= dragDirectionSlop) {
            dragDirection = if (moveY < 0) 1 else -1
            lastTouchY = y
        }
    }

    fun onTouchUp() {
        touching = false
        if (dragDirection != 0) lastUserScroll = uptimeMillis()
    }

    fun onBarMoveStarted(ignoreAutoShowAtTop: Boolean = false) {
        barMoving = true
        this.ignoreAutoShowAtTop = ignoreAutoShowAtTop
        // Clear any direction set by finger jitter during the hide-button tap.
        if (ignoreAutoShowAtTop) dragDirection = 0
    }

    fun onBarMoveEnded() {
        barMoving = false
        scrolledSinceRest = 0
        ignoreScrollUntil = uptimeMillis() + SCROLL_SETTLE_MS
    }

    /** Returns what the scroll of the page by [dy] to [scrollY] asks of the bar. */
    fun onPageScrolled(scrollY: Int, dy: Int): BarChange {
        if (dy == 0) return BarChange.NONE
        val now = uptimeMillis()
        val scrolledByUser =
            touching || (dragDirection != 0 && now - lastUserScroll < USER_SCROLL_GAP_MS)
        val settling = barMoving || now < ignoreScrollUntil
        // The top of the page shows the bar, except for non-upward scrolls while a manual hide
        // settles.
        if (scrollY <= 0) {
            val scrolledUpByUser = scrolledByUser && dragDirection < 0 && dy < 0
            return if (!scrolledUpByUser && settling && ignoreAutoShowAtTop) {
                BarChange.NONE
            } else {
                BarChange.SHOW
            }
        }
        if (!scrolledByUser) return BarChange.NONE
        if (dragDirection != 0 && (dy > 0) != (dragDirection > 0)) return BarChange.NONE
        lastUserScroll = now
        // Ignore script scrolls and compositor counter-scrolls while the bar moves and settles.
        if (settling) return BarChange.NONE

        val sameDirection = (dy > 0) == (scrolledSinceRest > 0)
        scrolledSinceRest = if (sameDirection) scrolledSinceRest + dy else dy
        return when {
            scrolledSinceRest > scrollThreshold && scrollY > barHeight -> BarChange.HIDE
            scrolledSinceRest < -scrollThreshold -> BarChange.SHOW
            else -> BarChange.NONE
        }
    }

    private companion object {
        const val SCROLL_SETTLE_MS = 400L
        const val USER_SCROLL_GAP_MS = 300L
    }
}
