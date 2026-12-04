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

package androidx.compose.integration.hero.socialfeed.macrobenchmark

import android.content.Intent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingGfxInfoMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.compose.integration.hero.common.macrobenchmark.HeroMacrobenchmarkDefaults
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import androidx.testutils.defaultComposeScrollingMetrics
import androidx.testutils.defaultMemoryMetrics
import androidx.testutils.findObjectOrThrow
import androidx.testutils.waitOrThrow
import androidx.testutils.waitUntilGoneOrThrow
import kotlin.math.roundToInt
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Scrolls a social feed, shown by a [Host]: ComposeViews in a RecyclerView, as apps built with
 * views show Compose content, or a LazyColumn. The feed loads its pages and images with the latency
 * they have in production, and [ImageLoadMetric] reports how often images were ready when shown.
 *
 * With [busyApp], the app also does the main thread work of a busy production app while it scrolls,
 * which leaves less of each frame for showing items: in production traces of a large feed, about a
 * third of the main thread's busy time while scrolling isn't showing items but the app's own work.
 *
 * Besides the default metrics, it measures what production apps measure while their feeds scroll:
 * frame drops and hangs per minute of scrolling and the share of scrolls without frame drops
 * ([FrameDropMetric]), and the main thread time spent showing items ([ItemMainThreadWorkMetric]).
 */
@LargeTest
@RunWith(Parameterized::class)
class SocialFeedScrollBenchmark(
    private val host: Host,
    private val scroll: Scroll,
    private val busyApp: Boolean,
) {
    @get:Rule val benchmarkRule = MacrobenchmarkRule()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @OptIn(ExperimentalMetricApi::class)
    @Test
    fun scroll() {
        benchmarkRule.measureRepeated(
            packageName = PackageName,
            metrics =
                defaultComposeScrollingMetrics() +
                    FrameTimingGfxInfoMetric() +
                    defaultMemoryMetrics() +
                    ImageLoadMetric() +
                    FrameDropMetric() +
                    ItemMainThreadWorkMetric() +
                    TraceSectionMetric(
                        "SimulatedAppWork",
                        label = "SimulatedAppWork",
                        mode = TraceSectionMetric.Mode.Sum,
                    ),
            compilationMode = CompilationMode.Full(),
            iterations = HeroMacrobenchmarkDefaults.ITERATIONS,
            setupBlock = {
                // Each iteration starts in a new process, so that it doesn't share caches or work
                // with the previous ones.
                killProcess()
                startActivityAndWait(
                    Intent("$PackageName.${host.activityAction}")
                        .putExtra("BUSY_APP", busyApp)
                        .putExtra("CACHE_WINDOW", host.cacheWindow)
                )
                // The feed shows its first items before the scroll is measured.
                device.waitOrThrow(Until.hasObject(host.feed), 5_000) {
                    "The feed isn't shown"
                }
                device.waitForIdle()
            },
        ) {
            val feed = device.findObjectOrThrow(host.feed)
            // Setting a gesture margin is important otherwise gesture nav is triggered.
            feed.setGestureMargin(device.displayWidth / 5)
            scroll.scroll(feed, device, host.loading)
        }
    }

    /** What shows the feed. */
    enum class Host(
        val activityAction: String,
        val feed: BySelector,
        /** The indicator shown at the end of the feed while the next page loads. */
        val loading: BySelector,
        val cacheWindow: Boolean = false,
    ) {
        /** A RecyclerView, which shows each item in a ComposeView. */
        RecyclerView(
            "SOCIAL_FEED_RECYCLER_VIEW_ACTIVITY",
            By.res(PackageName, "feed"),
            By.res(PackageName, "loading"),
        ),

        /** A LazyColumn, whose tags are exposed as resource ids. */
        LazyColumn("SOCIAL_FEED_LAZY_COLUMN_ACTIVITY", By.res("feed"), By.res("loading")),

        /** A LazyColumn that prefetches a whole viewport ahead of the scroll. */
        LazyColumnCacheWindow(
            "SOCIAL_FEED_LAZY_COLUMN_ACTIVITY",
            By.res("feed"),
            By.res("loading"),
            cacheWindow = true,
        ),
    }

    /** How the feed is scrolled. */
    enum class Scroll(private val gestures: Int) {
        /** A third of the screen at a time, letting the feed settle in between. */
        Drag(gestures = 20) {
            override fun gesture(feed: UiObject2, device: UiDevice) {
                // From center we scroll 2/3 of it which is 1/3 of the screen. A swipe, as
                // UiObject2.drag starts with a long press, which holds still and can show a ripple
                // on the item under it.
                val density =
                    InstrumentationRegistry.getInstrumentation()
                        .context
                        .resources
                        .displayMetrics
                        .density
                val center = feed.visibleCenter
                val endY = center.y / 3
                // UiObject2.drag's speed; each step of a swipe takes about 5ms.
                val seconds = (center.y - endY) / (DragSpeedDpPerSecond * density)
                val steps = (seconds / 0.005f).roundToInt().coerceAtLeast(1)
                device.swipe(center.x, center.y, center.x, endY, steps)
            }
        },

        /**
         * Many items in quick succession. Enough flings that a few long frames don't swing the
         * per-minute rates from one run to the next.
         */
        Fling(gestures = 15) {
            override fun gesture(feed: UiObject2, device: UiDevice) {
                feed.fling(Direction.DOWN)
            }
        };

        abstract fun gesture(feed: UiObject2, device: UiDevice)

        fun scroll(feed: UiObject2, device: UiDevice, loading: BySelector) {
            repeat(gestures) {
                // A gesture that starts while the next page loads would stop at the end of the
                // feed, so it waits for the page, which takes up to about 18 seconds.
                device.waitUntilGoneOrThrow(loading, 30_000) { "The next page didn't load" }
                val before = device.avatarPositions()
                gesture(feed, device)
                device.waitForIdle()
                // So that the iteration measures scrolling, not a feed that didn't move, and the
                // next gesture starts on a feed that stopped.
                checkOrDump(device, device.settledAvatarPositions() != before) {
                    "The feed didn't scroll"
                }
            }
        }
    }

    companion object {
        private const val PackageName =
            "androidx.compose.integration.hero.socialfeed.macrobenchmark.target"
        private const val DragSpeedDpPerSecond = 2_500

        /** The cases that run in CI: flings in both hosts, with and without a busy app. */
        @Parameterized.Parameters(name = "host={0},scroll={1},busyApp={2}")
        @JvmStatic
        fun parameters() =
            cases(
                hosts = listOf(Host.RecyclerView, Host.LazyColumn),
                scrolls = listOf(Scroll.Fling),
            )

        /** Every case, more than CI runs: return it from [parameters] to run it locally. */
        fun allParameters() = cases(hosts = Host.entries, scrolls = Scroll.entries)

        private fun cases(hosts: List<Host>, scrolls: List<Scroll>) = hosts.flatMap { host ->
            scrolls.flatMap { scroll ->
                listOf(false, true).map { busyApp -> arrayOf<Any>(host, scroll, busyApp) }
            }
        }
    }
}
