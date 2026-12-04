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

package androidx.compose.integration.hero.socialfeed.implementation.items

import androidx.compose.integration.hero.socialfeed.implementation.FeedItemUiState
import androidx.compose.runtime.Composable

@Composable
internal fun FeedItem(item: FeedItemUiState) {
    when (item) {
        is FeedItemUiState.Post -> Post(item)
        is FeedItemUiState.SuggestedAccounts -> SuggestedAccounts(item)
        is FeedItemUiState.Ad -> Ad(item)
    }
}

/** Which kind of item [this] is, for the hosts to reuse items of the same kind. */
internal val FeedItemUiState.contentType: Int
    get() =
        when (this) {
            is FeedItemUiState.Post -> 0
            is FeedItemUiState.SuggestedAccounts -> 1
            is FeedItemUiState.Ad -> 2
        }
