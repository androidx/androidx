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

import androidx.activity.ComponentActivity
import androidx.compose.integration.hero.socialfeed.implementation.appwork.SimulatedAppWork
import androidx.compose.integration.hero.socialfeed.implementation.hosts.SocialFeedLazyColumn
import androidx.compose.integration.hero.socialfeed.implementation.hosts.createSocialFeedRecyclerView
import androidx.compose.integration.hero.socialfeed.implementation.images.FeedImageLoader
import androidx.compose.integration.hero.socialfeed.implementation.images.LocalImageLoader
import androidx.compose.integration.hero.socialfeed.implementation.video.LocalVideoAutoplay
import androidx.compose.integration.hero.socialfeed.implementation.video.VideoAutoplay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * A social feed, like the ones social apps show, loaded page by page, in a RecyclerView
 * ([createSocialFeedRecyclerView]) or a LazyColumn ([SocialFeedLazyColumn]). It follows the
 * lifecycle of [activity], which shows it. With [busyApp], the app also does the main thread work
 * of a busy production app while the feed scrolls (see [SimulatedAppWork]).
 */
class SocialFeed(private val activity: ComponentActivity, busyApp: Boolean) :
    DefaultLifecycleObserver {
    internal val app = AppServices()
    internal val images = FeedImageLoader(activity)
    internal val pages = FeedPages(FeedRepository())
    internal val videos = VideoAutoplay(activity)
    private val scrollTracing = FeedScrollTracing(activity)
    private val appWork =
        if (busyApp) {
            SimulatedAppWork.busy(activity)
        } else {
            SimulatedAppWork.none()
        }

    /** The items loaded so far. */
    internal val items: List<FeedItemUiState>
        get() = pages.items

    init {
        activity.lifecycle.addObserver(this)
    }

    /** Called when a host binds the item at [position], before it shows it. */
    internal fun onItemBound(position: Int) {
        appWork.onItemBound()
        pages.onItemBound(position)
    }

    /** Called on the main thread when the feed starts or stops [scrolling]. */
    internal fun onScrollingChanged(scrolling: Boolean) {
        appWork.onScrollingChanged(scrolling)
        scrollTracing.onScrollingChanged(scrolling)
    }

    override fun onStart(owner: LifecycleOwner) {
        videos.start()
    }

    override fun onResume(owner: LifecycleOwner) {
        appWork.start(activity.window.decorView)
    }

    override fun onPause(owner: LifecycleOwner) {
        appWork.stop()
    }

    override fun onStop(owner: LifecycleOwner) {
        videos.stop()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        pages.release()
        images.release()
        videos.release()
    }
}

/**
 * What the items of [feed] need around them: the app's root, the theme, and the feed's images and
 * videos.
 *
 * Each ComposeView of a RecyclerView sets it up around its item, Surface included, on purpose: each
 * ComposeView of an app built with views sets up its own theme. A LazyColumn sets it up once,
 * around all its items.
 */
@Composable
internal fun SocialFeedContent(feed: SocialFeed, content: @Composable () -> Unit) {
    AppRoot(feed.app) {
        CompositionLocalProvider(
            LocalImageLoader provides feed.images,
            LocalVideoAutoplay provides feed.videos,
        ) {
            MaterialTheme(colorScheme = FeedColorScheme) { Surface(content = content) }
        }
    }
}

// Created once: a new color scheme isn't equal to the previous one, so the content couldn't skip
// recomposing when it is set again, as a RecyclerView's hosts do when they bind an item.
private val FeedColorScheme = lightColorScheme()
