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

import androidx.compose.foundation.clickable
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
import androidx.compose.integration.hero.socialfeed.implementation.FeedItemUiState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun Post(post: FeedItemUiState.Post) {
    Column {
        // Like posts in apps, which open when tapped; the feed doesn't open them.
        Column(Modifier.fillMaxWidth().clickable {}.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row {
                Avatar(post.author, 40.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Header(post.author, post.timeAgo)
                    PostText(post.text)
                    PostMedia(post.media)
                    Actions(post.actions)
                }
            }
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
private fun Header(author: UserUiState, timeAgo: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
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
        IconButton(onClick = {}, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
        }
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
            onClick = { liked = !liked },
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

private val VerifiedColor = Color(0xFF1D9BF0)
private val LikedColor = Color(0xFFFF3040)
