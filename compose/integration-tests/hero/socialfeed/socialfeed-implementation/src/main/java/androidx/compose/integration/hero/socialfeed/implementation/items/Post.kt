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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.integration.hero.socialfeed.implementation.ActionsUiState
import androidx.compose.integration.hero.socialfeed.implementation.CommentUiState
import androidx.compose.integration.hero.socialfeed.implementation.FeedItemUiState
import androidx.compose.integration.hero.socialfeed.implementation.LikedByUiState
import androidx.compose.integration.hero.socialfeed.implementation.LocalAnalyticsContext
import androidx.compose.integration.hero.socialfeed.implementation.LocalLogger
import androidx.compose.integration.hero.socialfeed.implementation.LocalSession
import androidx.compose.integration.hero.socialfeed.implementation.PostContext
import androidx.compose.integration.hero.socialfeed.implementation.PostText
import androidx.compose.integration.hero.socialfeed.implementation.R
import androidx.compose.integration.hero.socialfeed.implementation.TextSegment
import androidx.compose.integration.hero.socialfeed.implementation.UserUiState
import androidx.compose.integration.hero.socialfeed.implementation.images.FeedImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
internal fun Post(post: FeedItemUiState.Post) {
    val threadColor = MaterialTheme.colorScheme.outlineVariant
    Column {
        Column(
            Modifier.fillMaxWidth()
                // Like posts in apps, which open when tapped; the feed doesn't open them.
                .clickable {}
                .drawBehind {
                    // The thread line, from the author's avatar down to the friends who liked it.
                    val x = (16 + 20).dp.toPx()
                    drawLine(
                        threadColor,
                        Offset(x, 64.dp.toPx()),
                        Offset(x, size.height - 40.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row {
                Avatar(post.author, 40.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Header(post.author, post.timeAgo, post.context)
                    PostText(post.text)
                    PostMedia(post.media)
                    Actions(post.actions)
                    TopComments(post)
                }
            }
            LikedBy(post.likedBy)
        }
        FeedDivider()
    }
}

@Composable
internal fun Avatar(user: UserUiState, size: Dp) {
    FeedImage(
        user.avatar,
        contentDescription = stringResource(R.string.avatar_of, user.name),
        modifier = Modifier.size(size).clip(CircleShape),
    )
}

@Composable
internal fun FeedDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun Header(author: UserUiState, timeAgo: String, context: PostContext?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    author.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (author.isVerified) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.verified),
                        tint = VerifiedColor,
                        modifier = Modifier.padding(start = 4.dp).size(14.dp),
                    )
                }
                Text(
                    timeAgo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            when (context) {
                is PostContext.Text -> ContextLine(context.text)
                is PostContext.SongAndPlace -> SongAndPlace(context)
                null -> {}
            }
        }
        IconButton(onClick = {}, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
        }
    }
}

@Composable
internal fun ContextLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Rolls between the song and the place every few seconds. */
@Composable
private fun SongAndPlace(context: PostContext.SongAndPlace) {
    var showsSong by remember(context) { mutableStateOf(true) }
    LaunchedEffect(context) {
        while (true) {
            delay(3_000)
            showsSong = !showsSong
        }
    }
    AnimatedContent(
        showsSong,
        transitionSpec = {
            (slideInVertically { it } + fadeIn()) togetherWith
                (slideOutVertically { -it } + fadeOut())
        },
        label = "SongAndPlace",
    ) { song ->
        ContextLine(if (song) context.song else context.place)
    }
}

@Composable
private fun PostText(text: PostText) {
    var expanded by remember(text) { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val styledText =
        remember(text, linkColor) {
            buildAnnotatedString {
                for (segment in text.segments) {
                    when (segment) {
                        is TextSegment.Plain -> append(segment.text)
                        is TextSegment.Mention ->
                            withStyle(
                                SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)
                            ) {
                                append(segment.text)
                            }
                        is TextSegment.Hashtag,
                        is TextSegment.Link ->
                            withStyle(SpanStyle(color = linkColor)) { append(segment.text) }
                    }
                }
            }
        }
    Text(
        styledText,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp).clickable { expanded = !expanded },
    )
}

@Composable
internal fun Actions(actions: ActionsUiState) {
    var liked by remember(actions) { mutableStateOf(actions.isLiked) }
    // Logged with the app's contexts, like apps log interactions.
    val logger = LocalLogger.current
    val session = LocalSession.current
    val analytics = LocalAnalyticsContext.current
    val likesFromOthers = actions.likeCount - if (actions.isLiked) 1 else 0
    Row(
        Modifier.padding(top = 4.dp).offset(x = (-8).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Action(
            if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            stringResource(R.string.like),
            count = likesFromOthers + if (liked) 1 else 0,
            tint = if (liked) LikedColor else MaterialTheme.colorScheme.onSurface,
            onClick = {
                liked = !liked
                val event = if (liked) "like" else "unlike"
                logger.log("$event screen=${analytics.screen} user=${session.userId}")
            },
        )
        Action(
            Icons.Outlined.MailOutline,
            stringResource(R.string.reply),
            count = actions.replyCount,
        )
        Action(Icons.Filled.Refresh, stringResource(R.string.repost), count = actions.repostCount)
        Action(Icons.Outlined.Share, stringResource(R.string.share))
        Spacer(Modifier.weight(1f))
        Action(Icons.Outlined.Star, stringResource(R.string.save))
    }
}

@Composable
private fun Action(
    icon: ImageVector,
    description: String,
    count: Int? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
            Icon(
                icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        if (count != null) {
            Text(
                "$count",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(32.dp),
            )
        }
    }
}

@Composable
private fun TopComments(post: FeedItemUiState.Post) {
    Column(Modifier.padding(top = 4.dp)) {
        for (comment in post.topComments) {
            Comment(comment)
        }
    }
}

@Composable
private fun Comment(comment: CommentUiState) {
    var liked by remember(comment) { mutableStateOf(comment.isLiked) }
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Avatar(comment.author, 24.dp)
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.author.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    comment.timeAgo,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Text(
                comment.text,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { liked = !liked }, modifier = Modifier.size(28.dp)) {
            Icon(
                if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.like_comment),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun LikedBy(likedBy: LikedByUiState) {
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                for (friend in likedBy.friends) {
                    Avatar(friend, 16.dp)
                }
            }
        }
        val friendName = likedBy.friends.first().name
        val text =
            pluralStringResource(
                R.plurals.liked_by,
                likedBy.replyCount,
                friendName,
                likedBy.replyCount,
            )
        Text(
            remember(text, friendName) {
                buildAnnotatedString {
                    append(text)
                    val start = text.indexOf(friendName)
                    if (start >= 0) {
                        addStyle(
                            SpanStyle(fontWeight = FontWeight.SemiBold),
                            start,
                            start + friendName.length,
                        )
                    }
                }
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

private val VerifiedColor = Color(0xFF1D9BF0)
private val LikedColor = Color(0xFFFF3040)
