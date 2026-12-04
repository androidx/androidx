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

package androidx.compose.integration.hero.socialfeed.implementation.images

import androidx.compose.foundation.Image
import androidx.compose.integration.hero.socialfeed.implementation.ImageUiState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged

internal val LocalImageLoader =
    staticCompositionLocalOf<FeedImageLoader> { error("SocialFeedContent provides it") }

/**
 * The binding of the item that shows the composable, if the host recycles items. A new binding only
 * recomposes the images that read it, not the whole item.
 */
internal val LocalItemRecycling = compositionLocalOf<ItemRecycling?> { null }

/** Shows [image], or a placeholder until it is loaded. */
@Composable
internal fun FeedImage(image: ImageUiState, contentDescription: String?, modifier: Modifier) {
    val loader = LocalImageLoader.current
    val recycling = LocalItemRecycling.current
    val request = remember(loader, image, recycling) { FeedImageRequest(loader, image, recycling) }
    // Counts as shown as soon as any of it is visible.
    val tracked =
        modifier
            .onVisibilityChanged(minFractionVisible = 0f, callback = request::onVisibilityChanged)
            .drawWithContent {
                drawContent()
                if (request.bitmap != null) {
                    request.onBitmapDrawn()
                }
            }
    // The same node shows the placeholder and then the image, so that loading the image doesn't
    // replace it.
    val bitmap = request.bitmap
    val placeholder = MaterialTheme.colorScheme.surfaceVariant
    val painter =
        if (bitmap != null) {
            remember(bitmap) { BitmapPainter(bitmap) }
        } else {
            remember(placeholder) { ColorPainter(placeholder) }
        }
    Image(painter, contentDescription, tracked, contentScale = ContentScale.Crop)
}
