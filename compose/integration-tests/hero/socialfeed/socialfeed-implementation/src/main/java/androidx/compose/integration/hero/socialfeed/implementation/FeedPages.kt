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

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.tracing.Trace
import kotlin.random.Random

/**
 * The items of the feed, loaded page by page: the feed starts with [InitialItems] items, and when
 * an item fewer than [FetchDistance] items from the end is bound, the next [PageSize] items are
 * fetched. A fetch takes the time fetches of the next page took in production traces of a large
 * media feed on Android, including parsing the response, at a percentile picked from a fixed
 * sequence ([FetchMillis]). A `FeedPageFetch` trace section spans each fetch.
 *
 * Accessed on the main thread only.
 */
internal class FeedPages(private val repository: FeedRepository) {
    var items: List<FeedItemUiState> by mutableStateOf(page(start = 0, count = InitialItems))
        private set

    /** Whether the next page is being fetched, which the feed shows at its end. */
    var isLoading by mutableStateOf(false)
        private set

    /** Notified of the changes, for hosts that aren't written in Compose. */
    var listener: Listener? = null

    private val handler = Handler(Looper.getMainLooper())
    private val random = Random(seed = 11)
    private var fetches = 0

    /** Fetches the next page if the item at [position] is close to the end of the loaded ones. */
    fun onItemBound(position: Int) {
        val loadedCount = items.size
        if (isLoading || loadedCount >= ItemCount || position < loadedCount - FetchDistance) {
            return
        }
        isLoading = true
        listener?.onLoadingChanged()
        val fetch = ++fetches
        Trace.beginAsyncSection(FetchSection, fetch)
        handler.postDelayed(
            {
                Trace.endAsyncSection(FetchSection, fetch)
                val page =
                    page(start = loadedCount, count = minOf(PageSize, ItemCount - loadedCount))
                items = items + page
                isLoading = false
                listener?.onPageLoaded(loadedCount, page.size)
                listener?.onLoadingChanged()
            },
            FetchMillis.at(random.nextDouble() * 100).toLong(),
        )
    }

    /** Stops loading pages. */
    fun release() {
        handler.removeCallbacksAndMessages(null)
    }

    private fun page(start: Int, count: Int) = List(count) { repository.item(start + it) }

    interface Listener {
        /** Called when [isLoading] changes. */
        fun onLoadingChanged()

        /** Called when a page added [count] items from [start]. */
        fun onPageLoaded(start: Int, count: Int)
    }

    private companion object {
        const val ItemCount = 1_000
        const val InitialItems = 20
        const val PageSize = 10
        const val FetchDistance = 5
        const val FetchSection = "FeedPageFetch"

        // Rounded from production traces of a large media feed on Android. Capped at the 90th
        // percentile: the slowest fetches, of a minute or more, would leave the benchmark
        // scrolling at the end of the feed for the rest of an iteration.
        val FetchMillis =
            Percentiles(
                0.0 to 2000.0,
                10.0 to 3000.0,
                25.0 to 3700.0,
                50.0 to 4800.0,
                75.0 to 7000.0,
                90.0 to 18000.0,
            )
    }
}
