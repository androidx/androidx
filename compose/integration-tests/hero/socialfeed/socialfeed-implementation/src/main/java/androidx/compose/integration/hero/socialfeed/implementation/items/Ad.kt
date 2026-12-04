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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.integration.hero.socialfeed.implementation.FeedItemUiState
import androidx.compose.integration.hero.socialfeed.implementation.R
import androidx.compose.integration.hero.socialfeed.implementation.images.FeedImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A sponsored post, whose call to action takes the brand's color once it was visible for a moment.
 */
@Composable
internal fun Ad(ad: FeedItemUiState.Ad) {
    Column {
        var highlighted by remember(ad) { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Row(
                Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(ad.brand, 32.dp)
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(
                        ad.brand.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    ContextLine(stringResource(R.string.sponsored))
                }
                IconButton(onClick = {}, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                }
            }
            FeedImage(
                ad.image,
                contentDescription = null,
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio(1f),
            )
            CallToAction(
                ad,
                highlighted,
                Modifier.onVisibilityChanged(minDurationMs = CtaHighlightDelayMillis) { visible ->
                    if (visible) {
                        highlighted = true
                    }
                },
            )
            Column(Modifier.padding(horizontal = 16.dp)) {
                Actions(ad.actions)
                Text(
                    ad.caption,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FeedDivider()
    }
}

/**
 * The call to action of [ad], which takes the brand's color once [highlighted]. Its colors animate
 * in a composable of its own, so that only it recomposes while they do.
 */
@Composable
private fun CallToAction(ad: FeedItemUiState.Ad, highlighted: Boolean, modifier: Modifier) {
    val background by
        animateColorAsState(
            if (highlighted) ad.brandColor else MaterialTheme.colorScheme.surfaceVariant,
            animationSpec = tween(durationMillis = 600),
            label = "CtaBackground",
        )
    val content by
        animateColorAsState(
            if (highlighted) Color.White else MaterialTheme.colorScheme.onSurface,
            animationSpec = tween(durationMillis = 600),
            label = "CtaContent",
        )
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRect(background) }
            .clickable {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            ad.callToAction,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            modifier = Modifier.weight(1f),
        )
        Text("›", style = MaterialTheme.typography.titleMedium, color = content)
    }
}

private const val CtaHighlightDelayMillis = 1_500L
