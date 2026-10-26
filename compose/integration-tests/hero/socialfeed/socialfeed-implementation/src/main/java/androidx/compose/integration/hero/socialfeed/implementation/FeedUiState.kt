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

import androidx.compose.runtime.Immutable

/** An item of the feed, with what its UI shows. */
@Immutable
internal sealed interface FeedItemUiState {
    val id: Long

    @Immutable
    data class Post(
        override val id: Long,
        val author: UserUiState,
        val timeAgo: String,
        val text: PostText,
        val media: MediaUiState,
        val actions: ActionsUiState,
    ) : FeedItemUiState
}

@Immutable
internal data class UserUiState(
    val id: Int,
    val name: String,
    val avatar: ImageUiState,
    val isVerified: Boolean,
)

@Immutable internal data class ImageUiState(val url: String, val sizePx: Int)

/** The media of a post. */
@Immutable
internal sealed interface MediaUiState {
    @Immutable data class Image(val image: ImageUiState, val aspectRatio: Float) : MediaUiState
}

@Immutable
internal data class ActionsUiState(
    val likeCount: Int,
    val replyCount: Int,
    val repostCount: Int,
    val isLiked: Boolean,
)

/** The text of a post, split in the segments that are styled differently. */
@Immutable internal data class PostText(val segments: List<TextSegment>)

@Immutable
internal sealed interface TextSegment {
    val text: String

    @Immutable data class Plain(override val text: String) : TextSegment

    @Immutable data class Mention(override val text: String) : TextSegment

    @Immutable data class Hashtag(override val text: String) : TextSegment

    @Immutable data class Link(override val text: String) : TextSegment
}
