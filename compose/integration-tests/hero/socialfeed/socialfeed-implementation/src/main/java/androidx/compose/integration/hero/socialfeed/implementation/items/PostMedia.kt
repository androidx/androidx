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

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.integration.hero.socialfeed.implementation.MediaUiState
import androidx.compose.integration.hero.socialfeed.implementation.images.FeedImage
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Composable
internal fun PostMedia(media: MediaUiState) {
    when (media) {
        is MediaUiState.Image -> SingleImage(media)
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

internal val MediaShape = RoundedCornerShape(12.dp)
