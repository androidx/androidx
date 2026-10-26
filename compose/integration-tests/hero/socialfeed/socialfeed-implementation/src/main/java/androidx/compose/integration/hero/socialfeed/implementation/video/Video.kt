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

package androidx.compose.integration.hero.socialfeed.implementation.video

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.integration.hero.socialfeed.implementation.R
import androidx.compose.integration.hero.socialfeed.implementation.VideoUiState
import androidx.compose.integration.hero.socialfeed.implementation.images.FeedImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Shows [video]: its first frame until it plays, which it does while at least half of it is visible
 * (see [VideoAutoplay]), with the time left, the people tagged and its progress over it.
 */
@Composable
internal fun Video(video: VideoUiState, modifier: Modifier) {
    val autoplay = LocalVideoAutoplay.current
    // Only the video that starts or stops playing reads a change of the video that plays.
    val playing by
        remember(autoplay, video) { derivedStateOf { autoplay.playingVideo == video.id } }
    DisposableEffect(autoplay, video) {
        onDispose { autoplay.onVisibilityChanged(video.id, visible = false) }
    }
    // How long the video played, read from the player on every frame while it plays.
    var playedMillis by remember(video) { mutableLongStateOf(0L) }
    if (playing) {
        LaunchedEffect(autoplay, video) {
            while (true) {
                withFrameMillis { playedMillis = autoplay.playedMillis(video.id) }
            }
        }
    }
    val remainingSeconds by
        remember(video) {
            derivedStateOf {
                (video.durationMillis - playedMillis % video.durationMillis + 999) / 1000
            }
        }
    Box(
        modifier
            .onVisibilityChanged(minFractionVisible = 0.5f) {
                autoplay.onVisibilityChanged(video.id, it)
            }
            .clickable {}
    ) {
        FeedImage(
            video.firstFrame,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
        )
        if (playing) {
            VideoSurface(autoplay, video.id, Modifier.matchParentSize())
        } else {
            PlayIcon(Modifier.align(Alignment.Center))
        }
        Text(
            "${remainingSeconds / 60}:${(remainingSeconds % 60).toString().padStart(2, '0')}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier =
                Modifier.align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(OverlayColor)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        TaggedPeopleIcon(Modifier.align(Alignment.BottomStart))
        Box(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(3.dp)
                .background(Color.White.copy(alpha = 0.3f))
                // Read while drawing, so that the progress only redraws this line.
                .drawBehind {
                    val progress =
                        (playedMillis % video.durationMillis).toFloat() / video.durationMillis
                    drawRect(Color.White, size = size.copy(width = size.width * progress))
                }
        )
    }
}

@Composable
private fun PlayIcon(modifier: Modifier) {
    Box(
        modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = stringResource(R.string.play),
            tint = Color.White,
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun TaggedPeopleIcon(modifier: Modifier) {
    Box(
        modifier.padding(10.dp).size(26.dp).clip(CircleShape).background(OverlayColor).clickable {},
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Person,
            contentDescription = stringResource(R.string.tagged_people),
            tint = Color.White,
            modifier = Modifier.size(15.dp),
        )
    }
}

/** The view the video plays in, added when it starts playing. */
@Composable
private fun VideoSurface(autoplay: VideoAutoplay, id: Long, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null

                        override fun onSurfaceTextureAvailable(
                            texture: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) {
                            val surface = Surface(texture).also { surface = it }
                            autoplay.play(id, surface)
                        }

                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            // Released by the player, once it no longer draws to it.
                            autoplay.stopPlaying(id, surface, texture)
                            surface = null
                            return false
                        }

                        override fun onSurfaceTextureSizeChanged(
                            texture: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) = Unit

                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
            }
        },
        modifier = modifier,
    )
}

private val OverlayColor = Color.Black.copy(alpha = 0.6f)

internal val LocalVideoAutoplay =
    staticCompositionLocalOf<VideoAutoplay> { error("SocialFeedContent provides it") }
