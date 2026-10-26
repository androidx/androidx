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

package androidx.compose.integration.hero.socialfeed.implementation.appwork

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.integration.hero.socialfeed.implementation.Percentiles
import androidx.tracing.Trace
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Main thread work that an app does besides rendering while its feed scrolls.
 *
 * In production traces of large feeds, about a third of the main thread's busy time during
 * scrolling isn't showing items but the app's own work, such as visibility tracking, playback
 * control, scroll listeners and logging. It varies a lot from frame to frame, and heavy frames come
 * in clusters. It takes longer on slower phones, and it's about the same per second of scrolling at
 * any refresh rate, so a faster display has less of it per frame.
 *
 * So the work depends on the phone's class ([DeviceClass], from its memory) and on the display's
 * refresh rate as each scroll starts, which the display may change and the user may have lowered.
 * Every frame picks a percentile and does the work frames had at that percentile in those traces,
 * on phones of that class at that rate ([Profile.millis]). Part of it runs during the frame and the
 * rest after it ([Profile.inFrameShare]): light frames are mostly work during the frame, heavy ones
 * mostly work after it. To cluster heavy frames as in production, a frame reuses the previous
 * frame's percentile with probability [StickyPercentile], which doesn't change how much work frames
 * have overall. Binding an item does [BindMillis] more.
 *
 * The work after frames runs from a timer that reschedules itself about once a frame, at a random
 * point relative to vsync, and does the work the frames since its last run left. Like production's
 * timer-driven work, it starts before the lists' prefetch in some gaps between frames and after it
 * in others: in production traces of a large media feed, when a gap had both list prefetch work and
 * the app's own posted work, the app's work ran first in about 60% of them. Work posted from the
 * frame instead would always queue behind the prefetch the lists posted earlier in the frame.
 *
 * The work spins in a `SimulatedAppWork` trace section, so it uses the CPU like real work and can
 * be told apart in traces. It spins for the durations of those traces, which don't change with the
 * CPU: on a phone slower than the ones of its class in those traces, real work would take longer.
 * Only the frames that scroll the feed do work, with percentiles and timer delays from fixed seeds,
 * so that every run does the same work in the same frames of its scrolls.
 */
internal class SimulatedAppWork
private constructor(private val display: Display?, private val deviceClass: DeviceClass) {
    private var profile: Profile? = null
    private val random = Random(seed = 42)
    private val handler = Handler(Looper.getMainLooper())
    private var window: View? = null
    private var percentile = random.nextDouble() * 100
    private var isScrolling = false

    // A random of its own, so that how often the timer runs doesn't change the frames' percentiles.
    private val timerRandom = Random(seed = 43)
    private var frameIntervalMillis = 0.0
    private var afterFrameMillis = 0.0
    private var isTimerScheduled = false
    private val afterFrameTimer = Runnable { onTimer() }

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        onFrame()
        true
    }

    /** Starts doing work in the frames that draw [window] while the feed scrolls, until [stop]. */
    fun start(window: View) {
        if (display == null || this.window != null) {
            return
        }
        this.window = window
        window.viewTreeObserver.addOnPreDrawListener(preDrawListener)
    }

    fun stop() {
        window?.viewTreeObserver?.removeOnPreDrawListener(preDrawListener)
        window = null
        handler.removeCallbacks(afterFrameTimer)
        isTimerScheduled = false
        afterFrameMillis = 0.0
    }

    /** Called on the main thread when the feed starts or stops [scrolling]. */
    fun onScrollingChanged(scrolling: Boolean) {
        isScrolling = scrolling
        if (scrolling && display != null) {
            val refreshRateHz = display.refreshRate
            profile = profileFor(refreshRateHz, deviceClass)
            frameIntervalMillis = 1000.0 / refreshRateHz
            Trace.setCounter(RefreshRateCounter, refreshRateHz.toInt())
            Trace.setCounter(DeviceClassCounter, deviceClass.ordinal)
            if (window != null && !isTimerScheduled) {
                scheduleTimer()
            }
        }
    }

    /** Does the work of binding an item. */
    fun onItemBound() {
        if (display != null) {
            work(BindMillis)
        }
    }

    private fun onFrame() {
        val profile = profile ?: return
        if (!isScrolling) {
            return
        }
        if (random.nextDouble() >= StickyPercentile) {
            percentile = random.nextDouble() * 100
        }
        val millis = profile.millis.at(percentile)
        val inFrameMillis = millis * profile.inFrameShare.at(percentile)
        work(inFrameMillis)
        afterFrameMillis += millis - inFrameMillis
    }

    private fun onTimer() {
        isTimerScheduled = false
        val millis = afterFrameMillis
        afterFrameMillis = 0.0
        work(millis)
        // Once the feed stops scrolling, this last run did the work its last frames left.
        if (isScrolling) {
            scheduleTimer()
        }
    }

    // Between half a frame and one and a half frames, so that each run lands at a random point
    // relative to vsync and the timer still runs about once a frame.
    private fun scheduleTimer() {
        val delayMillis = frameIntervalMillis * (0.5 + timerRandom.nextDouble())
        handler.postDelayed(afterFrameTimer, delayMillis.roundToLong())
        isTimerScheduled = true
    }

    private fun work(millis: Double) {
        if (millis <= 0) {
            return
        }
        Trace.beginSection("SimulatedAppWork")
        try {
            val end = SystemClock.elapsedRealtimeNanos() + (millis * 1_000_000).toLong()
            while (SystemClock.elapsedRealtimeNanos() < end) {
                // Spins until the work is done.
            }
        } finally {
            Trace.endSection()
        }
    }

    /**
     * The work of frames on one kind of display, by percentile: [millis] of work in total, of which
     * the [inFrameShare] runs during the frame.
     */
    private class Profile(val millis: Percentiles, val inFrameShare: InFrameShare)

    /**
     * The share of a frame's work that runs during the frame, for frames below the median, from the
     * median to the 75th percentile, to the 90th, to the 99th, and above.
     */
    private class InFrameShare(
        private val belowP50: Double,
        private val p50ToP75: Double,
        private val p75ToP90: Double,
        private val p90ToP99: Double,
        private val aboveP99: Double,
    ) {
        fun at(percentile: Double) =
            when {
                percentile < 50 -> belowP50
                percentile < 75 -> p50ToP75
                percentile < 90 -> p75ToP90
                percentile < 99 -> p90ToP99
                else -> aboveP99
            }
    }

    companion object {
        // In production, a heavy frame was followed by another about 35 to 40% of the time, about
        // four times as often as if frames were independent. Reusing the percentile 30% of the time
        // reproduces that.
        private const val StickyPercentile = 0.3

        // The main thread work an app does for each item it binds, besides showing it, such as
        // logging the item and starting to track its visibility.
        private const val BindMillis = 1.0

        private const val RefreshRateCounter = "SimulatedAppWorkRefreshRate"
        private const val DeviceClassCounter = "SimulatedAppWorkDeviceClass"

        /** No other work: the feed alone. */
        fun none() = SimulatedAppWork(display = null, DeviceClass.High)

        /**
         * A busy app scrolling a feed in [context], with the work measured in production traces
         * while feeds scroll on phones of the same class, at the display's refresh rate.
         */
        fun busy(context: Context): SimulatedAppWork {
            // Looked up once, as the feed is created, so that scrolling doesn't pay for it.
            val display =
                context
                    .getSystemService(DisplayManager::class.java)
                    .getDisplay(Display.DEFAULT_DISPLAY)
            return SimulatedAppWork(display, DeviceClass.of(context))
        }

        private fun profileFor(refreshRateHz: Float, deviceClass: DeviceClass) =
            when {
                refreshRateHz < 75 ->
                    when (deviceClass) {
                        DeviceClass.Low -> Low60Hz
                        DeviceClass.Mid -> Mid60Hz
                        DeviceClass.High -> High60Hz
                    }
                refreshRateHz < 110 ->
                    when (deviceClass) {
                        DeviceClass.Low -> Low90Hz
                        DeviceClass.Mid -> Mid90Hz
                        DeviceClass.High -> High90Hz
                    }
                // No low-end phone in those traces had a 120Hz display.
                deviceClass == DeviceClass.High -> High120Hz
                else -> Mid120Hz
            }

        // The tables below are rounded from production traces of a large media feed on Android:
        // the app's own work in frames that scroll the feed, without the work of showing items, the
        // runtime's (such as garbage collection) and the profiler's. Stalls in the slowest 0.1% of
        // frames, which rest on a few frames, are capped at 100ms.
        private val Low60Hz =
            Profile(
                millis = percentiles(3.0, 4.2, 6.5, 10.0, 16.0, 21.5, 61.0, 100.0),
                inFrameShare = InFrameShare(0.82, 0.72, 0.67, 0.53, 0.09),
            )

        private val Mid60Hz =
            Profile(
                millis = percentiles(1.8, 2.9, 4.8, 8.2, 13.7, 22.0, 63.0, 100.0),
                inFrameShare = InFrameShare(0.82, 0.72, 0.67, 0.53, 0.09),
            )

        private val High60Hz =
            Profile(
                millis = percentiles(1.0, 1.4, 2.05, 3.5, 6.2, 9.1, 22.5, 100.0),
                inFrameShare = InFrameShare(0.78, 0.74, 0.63, 0.58, 0.14),
            )

        private val Low90Hz =
            Profile(
                millis = percentiles(1.8, 2.5, 3.7, 6.0, 10.5, 18.0, 52.0, 100.0),
                inFrameShare = InFrameShare(0.79, 0.78, 0.73, 0.54, 0.15),
            )

        private val Mid90Hz =
            Profile(
                millis = percentiles(1.2, 1.7, 2.75, 4.7, 7.1, 10.7, 27.0, 100.0),
                inFrameShare = InFrameShare(0.79, 0.78, 0.73, 0.54, 0.15),
            )

        private val High90Hz =
            Profile(
                millis = percentiles(0.85, 1.1, 1.5, 2.4, 4.1, 6.4, 13.7, 58.0),
                inFrameShare = InFrameShare(0.79, 0.78, 0.73, 0.54, 0.15),
            )

        private val Mid120Hz =
            Profile(
                millis = percentiles(1.05, 1.35, 1.8, 3.0, 5.0, 7.2, 15.0, 100.0),
                inFrameShare = InFrameShare(0.82, 0.74, 0.70, 0.60, 0.19),
            )

        private val High120Hz =
            Profile(
                millis = percentiles(0.65, 0.95, 1.4, 2.25, 3.7, 4.7, 8.8, 33.0),
                inFrameShare = InFrameShare(0.74, 0.84, 0.80, 0.74, 0.37),
            )

        /** The work at the 10th, 25th, 50th, 75th, 90th, 95th, 99th and 99.9th percentiles. */
        private fun percentiles(vararg millis: Double): Percentiles {
            val points = listOf(10.0, 25.0, 50.0, 75.0, 90.0, 95.0, 99.0, 99.9)
            return Percentiles(0.0 to 0.0, *points.zip(millis.toList()).toTypedArray())
        }
    }
}

/**
 * The class of a phone, as the production traces group phones by year class. From memory alone,
 * year class puts phones with up to 1.5GB in [Low], up to 3GB in [Mid] and the others in [High].
 */
internal enum class DeviceClass {
    Low,
    Mid,
    High;

    companion object {
        fun of(context: Context): DeviceClass {
            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            val gigabytes = memory.totalMem / (1024.0 * 1024 * 1024)
            return when {
                gigabytes <= 1.5 -> Low
                gigabytes <= 3 -> Mid
                else -> High
            }
        }
    }
}
