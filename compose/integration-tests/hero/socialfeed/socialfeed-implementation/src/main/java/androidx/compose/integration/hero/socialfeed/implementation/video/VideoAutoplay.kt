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

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.compose.integration.hero.socialfeed.implementation.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

/**
 * Plays the feed's videos while the feed scrolls: a video plays, muted and looping, while at least
 * half of it is visible, and the others show their first frame. When several are, the one that
 * became visible last plays. The video playing shows it in a view it adds when it starts playing
 * (see [play]), so items composed before they are shown don't create views.
 *
 * The video is a short generated clip (res/raw/social_feed_video.mp4), played by one player that
 * moves to the video playing. Like the players apps use, the player runs on a thread of its own, as
 * its calls go to the media server, and publishes its position for the videos to read.
 */
internal class VideoAutoplay(context: Context) {
    /** The id of the video that plays, or [NoVideo]. */
    var playingVideo by mutableLongStateOf(NoVideo)
        private set

    private val playerThread = HandlerThread("FeedVideoPlayer").apply { start() }
    private val playerHandler = Handler(playerThread.looper)

    // Accessed on the player thread only.
    private var player: MediaPlayer? = null
    private var isPrepared = false
    private var playerSurface: Surface? = null

    // Written on the player thread, read on the main thread.
    @Volatile private var playerMillis = 0
    @Volatile private var durationMillis = 0

    // Accessed on the main thread only.
    private val visibleVideos = LinkedHashSet<Long>()
    private var isStarted = false
    private var surfaceVideo = NoVideo
    private var playedMillis = 0L
    private var lastPlayerMillis = 0

    private val publishPosition =
        object : Runnable {
            override fun run() {
                val player = player
                if (isPrepared && player != null && player.isPlaying) {
                    playerMillis = player.currentPosition
                }
                playerHandler.postDelayed(this, PositionIntervalMillis)
            }
        }

    init {
        val video = context.resources.openRawResourceFd(R.raw.social_feed_video)
        playerHandler.post {
            player =
                MediaPlayer().apply {
                    video.use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                    isLooping = true
                    setVolume(0f, 0f)
                    setOnPreparedListener {
                        isPrepared = true
                        durationMillis = duration
                        if (playerSurface != null) {
                            start()
                        }
                    }
                    prepareAsync()
                }
        }
    }

    /** Plays videos, while the feed is shown. */
    fun start() {
        isStarted = true
        updatePlayingVideo()
        // Resumes the video that kept its surface while the feed wasn't shown.
        playerHandler.post {
            val player = player
            if (isPrepared && player != null && playerSurface != null && !player.isPlaying) {
                player.start()
                publishPositions()
            }
        }
    }

    /** Stops playing videos, when the feed is no longer shown. */
    fun stop() {
        isStarted = false
        updatePlayingVideo()
        // The feed's composition stops with it, so the video playing keeps its surface until the
        // feed is shown again.
        playerHandler.post {
            val player = player
            if (isPrepared && player != null && player.isPlaying) {
                player.pause()
            }
            playerHandler.removeCallbacks(publishPosition)
        }
    }

    /** Called when the video [id] becomes at least half visible, or less. */
    fun onVisibilityChanged(id: Long, visible: Boolean) {
        visibleVideos -= id
        if (visible) {
            visibleVideos += id
        }
        updatePlayingVideo()
    }

    /** Plays the video [id], which is the one playing, on [surface]. */
    fun play(id: Long, surface: Surface) {
        if (id != playingVideo) {
            return
        }
        surfaceVideo = id
        playedMillis = 0L
        lastPlayerMillis = 0
        playerMillis = 0
        playerHandler.post {
            val player = player ?: return@post
            playerSurface = surface
            player.setSurface(surface)
            if (isPrepared) {
                player.seekTo(0)
                player.start()
            }
            publishPositions()
        }
    }

    /**
     * Stops playing on [surface], of the video [id], when the video removes it, and releases the
     * surface and its [texture] once the player no longer uses them.
     */
    fun stopPlaying(id: Long, surface: Surface?, texture: SurfaceTexture) {
        if (id == surfaceVideo) {
            surfaceVideo = NoVideo
        }
        val posted = playerHandler.post {
            val player = player
            if (player != null && surface != null && surface === playerSurface) {
                playerSurface = null
                playerHandler.removeCallbacks(publishPosition)
                if (isPrepared) {
                    player.pause()
                }
                player.setSurface(null)
            }
            surface?.release()
            texture.release()
        }
        // The player thread quits when the feed is destroyed, before the last video removes its
        // surface.
        if (!posted) {
            surface?.release()
            texture.release()
        }
    }

    /**
     * How long the video [id] played since it started, across the loops of the clip, from the
     * position the player published.
     */
    fun playedMillis(id: Long): Long {
        if (id != surfaceVideo) {
            return 0L
        }
        val playerMillis = playerMillis
        playedMillis +=
            if (playerMillis >= lastPlayerMillis) {
                playerMillis - lastPlayerMillis
            } else {
                // The clip looped.
                durationMillis - lastPlayerMillis + playerMillis
            }
        lastPlayerMillis = playerMillis
        return playedMillis
    }

    /** Releases the player. */
    fun release() {
        stop()
        playerHandler.post {
            playerHandler.removeCallbacks(publishPosition)
            player?.release()
            player = null
            playerThread.quitSafely()
        }
    }

    // Publishes the position of the video playing, on the player thread, until it stops.
    private fun publishPositions() {
        playerHandler.removeCallbacks(publishPosition)
        publishPosition.run()
    }

    private fun updatePlayingVideo() {
        playingVideo = if (isStarted) visibleVideos.lastOrNull() ?: NoVideo else NoVideo
    }

    private companion object {
        const val NoVideo = -1L
        // About once per frame at 60Hz.
        const val PositionIntervalMillis = 16L
    }
}
