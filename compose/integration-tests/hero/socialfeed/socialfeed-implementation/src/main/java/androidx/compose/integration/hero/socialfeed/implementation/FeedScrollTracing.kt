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

package androidx.compose.integration.hero.socialfeed.implementation

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Choreographer
import android.view.Display
import androidx.tracing.Trace
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Traces each scroll of the feed for the benchmark's metrics: a `FeedScrolling` trace section spans
 * it, from when the feed starts moving until it stops, as its hosts report.
 *
 * While the feed scrolls, it also counts the vsyncs on which the main thread started no frame, the
 * way production apps count their feeds' frame drops: a Choreographer frame callback, posted again
 * on every frame, compares each frame's time with the previous one's, in vsync periods of the
 * display's refresh rate. After each frame but the first of a scroll, it sets the
 * `FeedSkippedFrames` trace counter to the vsyncs skipped before it. As each scroll starts, it sets
 * `FeedFrameIntervalNanos` to the vsync period and `FeedLargeFrameDropFrames` to the skipped vsyncs
 * that make a large frame drop: a 15th of a second, 4 at 60Hz.
 */
internal class FeedScrollTracing(context: Context) : Choreographer.FrameCallback {
    // Looked up once, as the feed is created, so that scrolling doesn't pay for it.
    private val display: Display? =
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private var scrolls = 0
    private var isScrolling = false
    private var frameIntervalNanos = 0L
    private var maxSkippedFrames = 0
    private var lastFrameTimeNanos = NoFrame

    /** Called on the main thread when the feed starts or stops [scrolling]. */
    fun onScrollingChanged(scrolling: Boolean) {
        if (scrolling == isScrolling) {
            return
        }
        isScrolling = scrolling
        val choreographer = Choreographer.getInstance()
        if (scrolling) {
            val refreshRate = display?.refreshRate?.takeIf { it in 30f..250f } ?: 60f
            frameIntervalNanos = (NanosPerSecond / refreshRate).toLong()
            maxSkippedFrames = atRefreshRate(MaxSkippedFramesAt60Hz, refreshRate)
            lastFrameTimeNanos = NoFrame
            Trace.setCounter(FrameIntervalCounter, frameIntervalNanos.toInt())
            Trace.setCounter(
                LargeDropCounter,
                atRefreshRate(LargeDropSkippedFramesAt60Hz, refreshRate),
            )
            Trace.beginAsyncSection(Section, ++scrolls)
            choreographer.postFrameCallback(this)
        } else {
            choreographer.removeFrameCallback(this)
            Trace.endAsyncSection(Section, scrolls)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (lastFrameTimeNanos != NoFrame) {
            val frames =
                ((frameTimeNanos - lastFrameTimeNanos).toFloat() / frameIntervalNanos).roundToInt()
            Trace.setCounter(SkippedFramesCounter, (frames - 1).coerceIn(0, maxSkippedFrames))
        }
        lastFrameTimeNanos = frameTimeNanos
        Choreographer.getInstance().postFrameCallback(this)
    }

    private companion object {
        const val Section = "FeedScrolling"
        const val SkippedFramesCounter = "FeedSkippedFrames"
        const val FrameIntervalCounter = "FeedFrameIntervalNanos"
        const val LargeDropCounter = "FeedLargeFrameDropFrames"
        const val NoFrame = -1L
        const val NanosPerSecond = 1_000_000_000f

        // A frame counts at most this many skipped vsyncs at 60Hz, so that a stall, such as a
        // garbage collection or the process being frozen, doesn't outweigh the scroll.
        const val MaxSkippedFramesAt60Hz = 100
        const val LargeDropSkippedFramesAt60Hz = 4

        /** [framesAt60Hz] vsyncs at 60Hz as vsyncs at [refreshRate], never fewer. */
        fun atRefreshRate(framesAt60Hz: Int, refreshRate: Float) =
            max(framesAt60Hz, (framesAt60Hz * refreshRate / 60f).roundToInt())
    }
}
