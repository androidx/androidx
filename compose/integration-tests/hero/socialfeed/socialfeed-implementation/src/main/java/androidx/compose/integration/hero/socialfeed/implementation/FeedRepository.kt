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

import androidx.compose.ui.graphics.Color
import kotlin.random.Random

/**
 * Builds the items of the feed, like a feed's server returns them. Each item is built from a random
 * generator seeded with its position, so that every run shows the same feed.
 *
 * Most items are posts. Every sixth item suggests accounts to follow and every tenth is an ad.
 */
internal class FeedRepository {
    fun item(position: Int): FeedItemUiState {
        val random = Random(seed = position)
        return when {
            position % 10 == 9 -> ad(position, random)
            position % 6 == 5 -> suggestedAccounts(position, random)
            else -> post(position, random)
        }
    }

    private fun post(position: Int, random: Random): FeedItemUiState.Post {
        val actions = actions(random)
        return FeedItemUiState.Post(
            id = position.toLong(),
            author = user(random),
            timeAgo = timeAgo(random),
            context = postContext(random),
            text = postText(random),
            media = media(position, random),
            actions = actions,
            topComments = List(2) { comment(random) },
            likedBy = LikedByUiState(List(3) { friend(random) }, replyCount = actions.replyCount),
        )
    }

    private fun postContext(random: Random): PostContext? =
        when (random.nextInt(4)) {
            0 -> PostContext.Text(Places.random(random))
            1 -> PostContext.Text("Suggested for you")
            2 ->
                PostContext.SongAndPlace(
                    song = "♫ artist_${random.nextInt(100)} · Song ${random.nextInt(100)}",
                    place = Places.random(random),
                )
            else -> null
        }

    private fun media(position: Int, random: Random): MediaUiState =
        when (position % 6) {
            0 ->
                MediaUiState.LinkPreview(
                    image("links/$position", sizePx = 240),
                    title = sentence(random, words = 5..10, end = ""),
                    domain = "example.com",
                )
            2 ->
                MediaUiState.Carousel(
                    List(random.nextInt(3, 6)) { page ->
                        // Every other carousel starts with a video.
                        if (page == 0 && position % 12 == 2) {
                            CarouselPage.Video(video(position, random))
                        } else {
                            CarouselPage.Image(image("posts/$position/$page", sizePx = 720))
                        }
                    }
                )
            3 ->
                MediaUiState.QuotedPost(
                    author = user(random),
                    text = sentences(random, count = 1..2),
                )
            4 -> MediaUiState.Video(video(position, random))
            else ->
                MediaUiState.Image(
                    image("posts/$position", sizePx = 720),
                    aspectRatio = if (random.nextInt(4) == 0) 0.8f else 1.33f,
                )
        }

    private fun video(position: Int, random: Random) =
        VideoUiState(
            id = position.toLong(),
            durationMillis = random.nextLong(10_000, 60_000),
            firstFrame = image("videos/$position", sizePx = 720),
        )

    private fun suggestedAccounts(position: Int, random: Random) =
        FeedItemUiState.SuggestedAccounts(
            id = position.toLong(),
            accounts =
                generateSequence { random.nextInt(UserCount) }
                    .distinct()
                    .take(8)
                    .map {
                        AccountUiState(user(it), followedBy = friend(random), isFollowing = false)
                    }
                    .toList(),
        )

    private fun ad(position: Int, random: Random) =
        FeedItemUiState.Ad(
            id = position.toLong(),
            brand = user(random),
            image = image("ads/$position", sizePx = 720),
            callToAction = "Shop now",
            brandColor = BrandColors.random(random),
            caption = sentences(random, count = 1..2),
            actions = actions(random),
        )

    // Most posts and comments are from different people, so their avatars rarely repeat.
    private fun user(random: Random) = user(random.nextInt(UserCount))

    // The viewer's friends like many posts, so their avatars repeat.
    private fun friend(random: Random) = user(UserCount + random.nextInt(FriendCount))

    private fun user(id: Int) =
        UserUiState(
            id = id,
            name = "user_$id",
            avatar = image("avatars/$id", sizePx = 160),
            isVerified = id % 3 == 0,
        )

    private fun comment(random: Random) =
        CommentUiState(
            author = user(random),
            timeAgo = timeAgo(random),
            text = sentence(random, words = 4..18),
            isLiked = false,
        )

    private fun timeAgo(random: Random) = "${random.nextInt(1, 24)}h"

    private fun image(path: String, sizePx: Int) =
        ImageUiState("https://example.com/$path.jpg", sizePx)

    // Posts have different words, like in a real feed, so that laying out their text costs what it
    // costs there: the text layout caches words, and repeated words would make it cheaper.
    private fun postText(random: Random) =
        PostText(
            buildList {
                add(TextSegment.Plain(sentence(random, words = 3..8, end = " with ")))
                add(TextSegment.Mention("@user_${random.nextInt(UserCount)}"))
                add(TextSegment.Plain(" " + sentences(random, count = 1..2) + " "))
                repeat(random.nextInt(1, 3)) {
                    add(TextSegment.Hashtag("#" + word(random)))
                    add(TextSegment.Plain(" "))
                }
                add(TextSegment.Plain(sentence(random, words = 2..4, end = ": ")))
                add(TextSegment.Link("example.com/posts/${random.nextInt(10_000)}"))
                if (random.nextBoolean()) {
                    add(TextSegment.Plain("\n\n" + sentence(random, words = 6..14)))
                }
            }
        )

    private fun sentences(random: Random, count: IntRange) =
        List(random.nextInt(count.first, count.last + 1)) { sentence(random, words = 5..16) }
            .joinToString(" ")

    private fun sentence(random: Random, words: IntRange, end: String = ".") =
        List(random.nextInt(words.first, words.last + 1)) { word(random) }
            .joinToString(" ")
            .replaceFirstChar { it.uppercase() } + end

    // Mostly common words, and some that are rarely seen, like names, slang and typos.
    private fun word(random: Random) =
        if (random.nextInt(4) == 0) {
            List(random.nextInt(2, 5)) { Syllables.random(random) }.joinToString("")
        } else {
            Words.random(random)
        }

    private fun actions(random: Random) =
        ActionsUiState(
            likeCount = random.nextInt(2_000),
            replyCount = random.nextInt(100),
            repostCount = random.nextInt(50),
            isLiked = random.nextInt(5) == 0,
        )

    private companion object {
        const val UserCount = 5_000
        const val FriendCount = 150
        val Places =
            listOf("Lisbon, Portugal", "Porto, Portugal", "London, UK", "Zurich, Switzerland")
        val Words =
            ("about after again almost also always another answer around away back before " +
                    "behind best better between beyond bike black blue boat book bread bright " +
                    "brother build busy cafe city clean close coast coffee cold color corner " +
                    "could country course dance dark daughter design dinner door dream drive " +
                    "early earth easy evening every family far farm fast favorite feel field " +
                    "film finally first fish floor flower food forest forward fresh friend " +
                    "friday garden gentle glass golden good great green guitar happy harbor " +
                    "heavy hello here hill holiday home honest hour house idea island journey " +
                    "kitchen lake language last late laugh learn light little long lovely lunch " +
                    "market maybe measure memory middle morning mother mountain music nature " +
                    "near never night north nothing ocean office open orange outside paint " +
                    "paper park party people perfect phone picture place plan plant quiet " +
                    "rain ready really recipe river road room run sailing salt season second " +
                    "share ship short simple slow small smile snow soft something song soon " +
                    "south spring square station still stone story street strong summer sunday " +
                    "sunset sweet table talk tea team thank today together tomorrow town train " +
                    "travel tree trip under until valley village visit walk warm watch water " +
                    "weather weekend welcome west white wind window winter wonderful wood " +
                    "work world write yellow yesterday young")
                .split(" ")
        val Syllables =
            ("ba be bi bo bu da de di do du ka ke ki ko ku la le li lo lu ma me mi mo mu na ne " +
                    "ni no nu ra re ri ro ru sa se si so su ta te ti to tu va ve vi vo vu za ze")
                .split(" ")
        val BrandColors =
            listOf(Color(0xFF0064E0), Color(0xFF00897B), Color(0xFFE64A19), Color(0xFF6A1B9A))
    }
}
