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

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeed
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeedContent
import androidx.compose.integration.hero.socialfeed.implementation.items.FeedItem
import androidx.compose.integration.hero.socialfeed.implementation.items.contentType
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId

/** Shows [feed] in a LazyColumn, with the same items as [createSocialFeedRecyclerView]. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SocialFeedLazyColumn(feed: SocialFeed) {
    SocialFeedContent(feed) {
        LazyColumn(
            // The benchmark finds the feed by its tag.
            Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag("feed"),
            contentPadding = WindowInsets.systemBars.asPaddingValues(),
            // The end of the feed would show overscroll, whose frames cost more: off, as in the
            // other hero benchmarks.
            overscrollEffect = null,
        ) {
            items(feed.items, key = { it.id }, contentType = { it.contentType }) { item ->
                FeedItem(item)
            }
        }
    }
}
