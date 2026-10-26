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
import androidx.compose.ui.graphics.Color

/** An item of the feed, with what its UI shows. */
@Immutable
internal sealed interface FeedItemUiState {
    val id: Long

    @Immutable
    data class Post(
        override val id: Long,
        val author: UserUiState,
        val timeAgo: String,
        val context: PostContext?,
        val text: PostText,
        val media: MediaUiState,
        val actions: ActionsUiState,
        val topComments: List<CommentUiState>,
        val likedBy: LikedByUiState,
    ) : FeedItemUiState

    @Immutable
    data class SuggestedAccounts(override val id: Long, val accounts: List<AccountUiState>) :
        FeedItemUiState

    @Immutable
    data class Ad(
        override val id: Long,
        val brand: UserUiState,
        val image: ImageUiState,
        val callToAction: String,
        /** The color the call to action takes once the ad was seen. */
        val brandColor: Color,
        val caption: String,
        val actions: ActionsUiState,
    ) : FeedItemUiState
}

/** The line below the author of a post. */
@Immutable
internal sealed interface PostContext {
    @Immutable data class Text(val text: String) : PostContext

    /** The song a post uses and where it was taken, which take turns. */
    @Immutable data class SongAndPlace(val song: String, val place: String) : PostContext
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

    @Immutable data class Carousel(val pages: List<CarouselPage>) : MediaUiState

    @Immutable data class QuotedPost(val author: UserUiState, val text: String) : MediaUiState

    @Immutable
    data class LinkPreview(val image: ImageUiState, val title: String, val domain: String) :
        MediaUiState

    @Immutable data class Video(val video: VideoUiState) : MediaUiState
}

@Immutable
internal sealed interface CarouselPage {
    @Immutable data class Image(val image: ImageUiState) : CarouselPage

    @Immutable data class Video(val video: VideoUiState) : CarouselPage
}

@Immutable
internal data class VideoUiState(
    val id: Long,
    val durationMillis: Long,
    val firstFrame: ImageUiState,
)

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

@Immutable
internal data class CommentUiState(
    val author: UserUiState,
    val timeAgo: String,
    val text: String,
    val isLiked: Boolean,
)

/** The friends of the viewer who liked a post, and how many replies it has. */
@Immutable internal data class LikedByUiState(val friends: List<UserUiState>, val replyCount: Int)

@Immutable
internal data class AccountUiState(
    val user: UserUiState,
    val followedBy: UserUiState,
    val isFollowing: Boolean,
)
