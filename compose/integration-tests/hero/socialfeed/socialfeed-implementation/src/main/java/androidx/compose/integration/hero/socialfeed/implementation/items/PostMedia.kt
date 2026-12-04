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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.integration.hero.socialfeed.implementation.CarouselPage
import androidx.compose.integration.hero.socialfeed.implementation.MediaUiState
import androidx.compose.integration.hero.socialfeed.implementation.images.FeedImage
import androidx.compose.integration.hero.socialfeed.implementation.video.Video
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun PostMedia(media: MediaUiState) {
    when (media) {
        is MediaUiState.Image -> SingleImage(media)
        is MediaUiState.Carousel -> Carousel(media)
        is MediaUiState.QuotedPost -> QuotedPost(media)
        is MediaUiState.LinkPreview -> LinkPreview(media)
        is MediaUiState.Video ->
            Video(
                media.video,
                Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio(0.8f).clip(MediaShape),
            )
    }
}

@Composable
private fun SingleImage(media: MediaUiState.Image) {
    FeedImage(
        media.image,
        contentDescription = null,
        modifier =
            Modifier.padding(top = 8.dp)
                .fillMaxWidth()
                .aspectRatio(media.aspectRatio)
                .clip(MediaShape)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, MediaShape),
    )
}

@Composable
private fun Carousel(media: MediaUiState.Carousel) {
    // Starts on the first page for each post, also in a recycled host.
    val pagerState = remember(media) { PagerState { media.pages.size } }
    Box(Modifier.padding(top = 8.dp)) {
        HorizontalPager(
            pagerState,
            pageSpacing = 8.dp,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(MediaShape),
        ) { index ->
            when (val page = media.pages[index]) {
                is CarouselPage.Image ->
                    FeedImage(
                        page.image,
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                // Plays only while its page is shown, as the others aren't visible.
                is CarouselPage.Video -> Video(page.video, Modifier.fillMaxWidth().aspectRatio(1f))
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(media.pages.size) { index ->
                val alpha = if (index == pagerState.currentPage) 1f else 0.5f
                Box(
                    Modifier.size(6.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = alpha))
                )
            }
        }
    }
}

@Composable
private fun QuotedPost(media: MediaUiState.QuotedPost) {
    Column(
        Modifier.padding(top = 8.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MediaShape)
            .clip(MediaShape)
            .clickable {}
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(media.author, 20.dp)
            Text(
                media.author.name,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            media.text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun LinkPreview(media: MediaUiState.LinkPreview) {
    Row(
        Modifier.padding(top = 8.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MediaShape)
            .clip(MediaShape)
            .clickable {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedImage(media.image, contentDescription = null, modifier = Modifier.size(84.dp))
        Column(Modifier.padding(horizontal = 12.dp)) {
            Text(
                media.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                media.domain,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

internal val MediaShape = RoundedCornerShape(12.dp)
