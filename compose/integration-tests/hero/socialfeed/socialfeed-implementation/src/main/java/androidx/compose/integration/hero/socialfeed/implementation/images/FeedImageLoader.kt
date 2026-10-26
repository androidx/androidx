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

import android.app.ActivityManager
import android.content.Context
import android.util.LruCache
import androidx.compose.integration.hero.socialfeed.implementation.ImageUiState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.tracing.trace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Loads the feed's images in the background, and keeps the recently used ones in a memory cache of
 * a quarter of the app's memory, as image loaders such as Coil do by default. Each image is decoded
 * from a file that the app painted when it first ran (see [FeedPictures]).
 */
internal class FeedImageLoader(context: Context) {
    private val memoryCache =
        object : LruCache<String, ImageBitmap>(memoryCacheBytes(context)) {
            override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
        }
    private val pictures = FeedPictures(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The bitmap of [image], if the memory cache has it. */
    fun cached(image: ImageUiState): ImageBitmap? = memoryCache.get(image.url)

    /** Loads [image] and calls [onLoaded] with its bitmap, on a background thread. */
    fun load(image: ImageUiState, onLoaded: (ImageBitmap) -> Unit): Job = scope.launch {
        val bitmap = pictures.decode(seed = image.url.hashCode(), image.sizePx)
        // The request may have been cancelled while the picture was decoded.
        ensureActive()
        memoryCache.put(image.url, bitmap)
        onLoaded(bitmap)
    }

    fun release() {
        scope.cancel()
    }
}

private fun memoryCacheBytes(context: Context): Int =
    trace("FeedImageLoader:memoryCacheBytes") {
        val memoryClassMegabytes = context.getSystemService(ActivityManager::class.java).memoryClass
        memoryClassMegabytes * 1024 * 1024 / 4
    }

/**
 * One binding of a list item to a view that a RecyclerView recycles. When the view is recycled, the
 * images of the item stop loading, as image loaders stop loading the images of recycled views. The
 * RecyclerView host provides a new one each time it binds an item, with [LocalItemRecycling].
 */
internal class ItemRecycling {
    private val requests = mutableSetOf<FeedImageRequest>()
    private var recycled = false

    /** Adds [request], unless the item is already recycled, and returns whether it did. */
    fun add(request: FeedImageRequest): Boolean =
        synchronized(this) {
            if (!recycled) {
                requests += request
            }
            !recycled
        }

    fun remove(request: FeedImageRequest) {
        synchronized(this) { requests -= request }
    }

    /** Stops loading the images of the item, as its view is recycled. */
    fun recycle() {
        val recycledRequests =
            synchronized(this) {
                recycled = true
                requests.toList().also { requests.clear() }
            }
        recycledRequests.forEach { it.cancelLoad() }
    }
}

/**
 * An image loaded by a [FeedImageLoader] while the composable that shows it remembers it, and while
 * [recycling], if any, doesn't recycle the item that shows it.
 */
internal class FeedImageRequest(
    private val loader: FeedImageLoader,
    private val image: ImageUiState,
    private val recycling: ItemRecycling?,
) : RememberObserver {
    var bitmap by mutableStateOf(loader.cached(image))
        private set

    private var job: Job? = null

    override fun onRemembered() {
        if (recycling == null || recycling.add(this)) {
            startLoad()
        }
    }

    override fun onForgotten() {
        recycling?.remove(this)
        cancelLoad()
        // The memory cache keeps it, if it has room.
        bitmap = null
    }

    override fun onAbandoned() = Unit

    fun cancelLoad() {
        synchronized(this) {
            job?.cancel()
            job = null
        }
    }

    private fun startLoad() {
        if (bitmap == null) {
            // It may have been loaded since, for another request.
            bitmap = loader.cached(image)
        }
        synchronized(this) {
            if (bitmap == null && job == null) {
                job = loader.load(image) { bitmap = it }
            }
        }
    }
}
