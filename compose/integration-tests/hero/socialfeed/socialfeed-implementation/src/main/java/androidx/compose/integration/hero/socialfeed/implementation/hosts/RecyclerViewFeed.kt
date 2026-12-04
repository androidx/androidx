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

package androidx.compose.integration.hero.socialfeed.implementation.hosts

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.compose.integration.hero.socialfeed.implementation.FeedPages
import androidx.compose.integration.hero.socialfeed.implementation.R
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeed
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeedContent
import androidx.compose.integration.hero.socialfeed.implementation.images.ItemRecycling
import androidx.compose.integration.hero.socialfeed.implementation.images.LocalItemRecycling
import androidx.compose.integration.hero.socialfeed.implementation.items.FeedItem
import androidx.compose.integration.hero.socialfeed.implementation.items.contentType
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Shows [feed] in a RecyclerView, each item in a ComposeView, and a progress indicator at its end
 * while a page loads.
 */
fun createSocialFeedRecyclerView(context: Context, feed: SocialFeed): View {
    val items = SocialFeedAdapter(feed)
    val loading = LoadingAdapter()
    val recycler =
        RecyclerView(context).apply {
            id = R.id.feed
            // Scrolls under the system bars, with its first and last items clear of them.
            fitsSystemWindows = true
            clipToPadding = false
            // The end of the loaded pages would show overscroll, whose frames cost more: off, as in
            // the other hero benchmarks.
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutManager = LinearLayoutManager(context)
            // Like the LazyColumn, whose items don't animate, so that both do the same work.
            itemAnimator = null
            adapter = ConcatAdapter(items, loading)
            addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        feed.onScrollingChanged(newState != RecyclerView.SCROLL_STATE_IDLE)
                    }
                }
            )
        }
    feed.pages.listener =
        object : FeedPages.Listener {
            override fun onLoadingChanged() {
                // Pages start loading while items are bound, in a layout or a prefetch, when the
                // adapters can't change.
                recycler.post { loading.isShown = feed.pages.isLoading }
            }

            override fun onPageLoaded(start: Int, count: Int) {
                items.notifyItemRangeInserted(start, count)
            }
        }
    return recycler
}

private class SocialFeedHolder(val host: ComposeView) : RecyclerView.ViewHolder(host) {
    var recycling = ItemRecycling()
}

private class SocialFeedAdapter(private val feed: SocialFeed) :
    RecyclerView.Adapter<SocialFeedHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SocialFeedHolder {
        val host =
            ComposeView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
        return SocialFeedHolder(host)
    }

    override fun onBindViewHolder(holder: SocialFeedHolder, position: Int) {
        feed.onItemBound(position)
        val item = feed.items[position]
        val recycling = ItemRecycling()
        holder.recycling = recycling
        // A recycled host keeps its composition, which recomposes with the new item.
        holder.host.setContent {
            SocialFeedContent(feed) {
                CompositionLocalProvider(LocalItemRecycling provides recycling) { FeedItem(item) }
            }
        }
    }

    override fun onViewRecycled(holder: SocialFeedHolder) {
        holder.recycling.recycle()
    }

    override fun getItemCount() = feed.items.size

    override fun getItemViewType(position: Int) = feed.items[position].contentType
}

private class LoadingAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var isShown = false
        set(value) {
            if (value == field) {
                return
            }
            field = value
            if (value) {
                notifyItemInserted(0)
            } else {
                notifyItemRemoved(0)
            }
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val indicator =
            FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                addView(
                    // The benchmark waits until it is gone before it scrolls.
                    ProgressBar(parent.context).apply { id = R.id.loading },
                    FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER),
                )
            }
        return object : RecyclerView.ViewHolder(indicator) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit

    override fun getItemCount() = if (isShown) 1 else 0
}
