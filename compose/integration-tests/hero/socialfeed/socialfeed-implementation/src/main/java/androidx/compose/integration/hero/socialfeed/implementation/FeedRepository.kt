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

import kotlin.random.Random

/**
 * Builds the items of the feed, like a feed's server returns them. Each item is built from a random
 * generator seeded with its position, so that every run shows the same feed.
 */
internal class FeedRepository {
    fun item(position: Int): FeedItemUiState {
        val random = Random(seed = position)
        return FeedItemUiState.Post(
            id = position.toLong(),
            author = user(random),
            timeAgo = "${random.nextInt(1, 24)}h",
            text = postText(random),
            media =
                MediaUiState.Image(
                    image("posts/$position", sizePx = 720),
                    aspectRatio = if (random.nextInt(4) == 0) 0.8f else 1.33f,
                ),
            actions = actions(random),
        )
    }

    // Most posts are from different people, so their avatars rarely repeat.
    private fun user(random: Random): UserUiState {
        val id = random.nextInt(UserCount)
        return UserUiState(
            id = id,
            name = "user_$id",
            avatar = image("avatars/$id", sizePx = 160),
            isVerified = random.nextInt(3) == 0,
        )
    }

    private fun image(path: String, sizePx: Int) =
        ImageUiState("https://example.com/$path.jpg", sizePx)

    private fun postText(random: Random) =
        PostText(
            buildList {
                add(TextSegment.Plain("Spent the weekend rebuilding our feed with "))
                add(TextSegment.Mention("@user_${random.nextInt(UserCount)}"))
                add(
                    TextSegment.Plain(
                        " and it finally scrolls the way it should. Some notes on what changed, " +
                            "what didn't, and what we would do differently next time "
                    )
                )
                add(TextSegment.Hashtag("#android"))
                add(TextSegment.Plain(" "))
                add(TextSegment.Hashtag("#compose"))
                add(TextSegment.Plain(". Full write up: "))
                add(TextSegment.Link("example.com/posts/${random.nextInt(10_000)}"))
                if (random.nextBoolean()) {
                    add(
                        TextSegment.Plain(
                            "\n\nAlso, thank you to everyone who sent feedback on the first version."
                        )
                    )
                }
            }
        )

    private fun actions(random: Random) =
        ActionsUiState(
            likeCount = random.nextInt(2_000),
            replyCount = random.nextInt(100),
            repostCount = random.nextInt(50),
            isLiked = random.nextInt(5) == 0,
        )

    private companion object {
        const val UserCount = 5_000
    }
}
