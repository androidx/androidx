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

package androidx.compose.integration.hero.socialfeed.implementation.hosts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeed
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeedContent
import androidx.compose.integration.hero.socialfeed.implementation.items.FeedItem
import androidx.compose.integration.hero.socialfeed.implementation.items.contentType
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp

/**
 * Shows [feed] in a LazyColumn, with the same items as [createSocialFeedRecyclerView], and a
 * progress indicator at its end while a page loads. Items ahead of the scroll are prefetched within
 * [cacheWindow], or the LazyColumn's default one.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SocialFeedLazyColumn(feed: SocialFeed, cacheWindow: LazyLayoutCacheWindow? = null) {
    val state = rememberLazyListState()
    LaunchedEffect(state, feed) {
        snapshotFlow { state.isScrollInProgress }.collect(feed::onScrollingChanged)
    }
    SocialFeedContent(feed) {
        LazyColumn(
            // The benchmark finds the feed by its tag.
            Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag("feed"),
            state = state,
            contentPadding = WindowInsets.systemBars.asPaddingValues(),
            // The end of the loaded pages would show overscroll, whose frames cost more: off, as
            // in the other hero benchmarks.
            overscrollEffect = null,
            cacheWindow = cacheWindow ?: LazyListDefaults.cacheWindow(state),
        ) {
            itemsIndexed(
                feed.items,
                key = { _, item -> item.id },
                { _, item -> item.contentType },
            ) { position, item ->
                FeedItem(item)
                // Once it enters composition, which is when a RecyclerView would bind it, also in
                // prefetch.
                DisposableEffect(position) {
                    feed.onItemBound(position)
                    onDispose {}
                }
            }
            if (feed.pages.isLoading) {
                item(contentType = "Loading") {
                    // The benchmark waits until it is gone before it scrolls.
                    Box(
                        Modifier.fillMaxWidth().padding(16.dp).testTag("loading"),
                        Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}
