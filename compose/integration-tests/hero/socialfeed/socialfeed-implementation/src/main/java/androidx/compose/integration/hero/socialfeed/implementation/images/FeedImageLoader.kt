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
import androidx.compose.integration.hero.socialfeed.implementation.Percentiles
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.tracing.Trace
import androidx.tracing.trace
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Loads the feed's images like image loaders load them from a network.
 *
 * Recently used images come from a memory cache of a quarter of the app's memory, as image loaders
 * such as Coil do by default. Images loaded before come from a disk cache, and others from the
 * network, at most [MaxNetworkLoads] at a time. Loads from disk and from the network take the time
 * they took in production traces of a large media feed on Android ([DiskMillis], [NetworkMillis]),
 * at a percentile that each image keeps in every run. Then each image is decoded from a file that
 * the app painted when it first ran (see [FeedPictures]).
 */
internal class FeedImageLoader(context: Context) {
    private val memoryCache =
        object : LruCache<String, ImageBitmap>(memoryCacheBytes(context)) {
            override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
        }
    private val pictures = FeedPictures(context)
    // The urls of the images loaded so far, which the disk cache has.
    private val diskCache = Collections.synchronizedSet(HashSet<String>())
    private val networkLoads = Semaphore(MaxNetworkLoads)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The bitmap of [image], if the memory cache has it. */
    fun cached(image: ImageUiState): ImageBitmap? = memoryCache.get(image.url)

    /** Loads [image] and calls [onLoaded] with its bitmap, on a background thread. */
    fun load(image: ImageUiState, onLoaded: (ImageBitmap) -> Unit): Job = scope.launch {
        // The same image takes as long to load in every run, so that runs differ less.
        val percentile = Random(image.url.hashCode()).nextDouble() * 100
        if (image.url in diskCache) {
            delay(DiskMillis.at(percentile).toLong())
        } else {
            networkLoads.withPermit { delay(NetworkMillis.at(percentile).toLong()) }
            diskCache += image.url
        }
        val bitmap = pictures.decode(seed = image.url.hashCode(), image.sizePx)
        // The request may have been cancelled while the picture was decoded.
        ensureActive()
        memoryCache.put(image.url, bitmap)
        onLoaded(bitmap)
    }

    fun release() {
        scope.cancel()
    }

    private companion object {
        const val MaxNetworkLoads = 6

        // Rounded from production traces of a large media feed on Android.
        val DiskMillis =
            Percentiles(
                0.0 to 0.0,
                10.0 to 2.0,
                25.0 to 5.0,
                50.0 to 15.0,
                75.0 to 50.0,
                90.0 to 130.0,
                95.0 to 220.0,
                99.0 to 500.0,
            )

        // Rounded from production traces of a large media feed on Android.
        val NetworkMillis =
            Percentiles(
                0.0 to 20.0,
                10.0 to 40.0,
                25.0 to 80.0,
                50.0 to 200.0,
                75.0 to 600.0,
                90.0 to 2000.0,
                95.0 to 4300.0,
                99.0 to 22000.0,
            )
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
 *
 * Each time the image becomes visible, it increments the `FeedImagesShown` trace counter and, if it
 * isn't loaded yet, emits a `FeedImagePlaceholder` section that spans the time its placeholder is
 * visible, until the image is first drawn ([onBitmapDrawn]).
 */
internal class FeedImageRequest(
    private val loader: FeedImageLoader,
    private val image: ImageUiState,
    private val recycling: ItemRecycling?,
) : RememberObserver {
    var bitmap by mutableStateOf(loader.cached(image))
        private set

    // Guarded by this, as images load on another thread.
    private var job: Job? = null
    private var placeholderCookie = NoCookie

    override fun onRemembered() {
        if (recycling == null || recycling.add(this)) {
            startLoad()
        }
    }

    override fun onForgotten() {
        recycling?.remove(this)
        cancelLoad()
        synchronized(this) {
            endPlaceholder()
            // The memory cache keeps it, if it has room.
            bitmap = null
        }
    }

    override fun onAbandoned() = Unit

    fun cancelLoad() {
        synchronized(this) {
            job?.cancel()
            job = null
        }
    }

    /** Called on the main thread when the image becomes [visible], or stops being visible. */
    fun onVisibilityChanged(visible: Boolean) {
        synchronized(this) {
            if (!visible) {
                endPlaceholder()
                return
            }
            Trace.setCounter(ShownCounter, shownCount.incrementAndGet())
            if (bitmap == null) {
                placeholderCookie = nextCookie.incrementAndGet()
                Trace.beginAsyncSection(PlaceholderSection, placeholderCookie)
            }
        }
    }

    /** Called on the main thread when a frame draws the loaded image. */
    fun onBitmapDrawn() {
        synchronized(this) { endPlaceholder() }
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

    // Called while holding the lock.
    private fun endPlaceholder() {
        if (placeholderCookie != NoCookie) {
            Trace.endAsyncSection(PlaceholderSection, placeholderCookie)
            placeholderCookie = NoCookie
        }
    }

    private companion object {
        const val ShownCounter = "FeedImagesShown"
        const val PlaceholderSection = "FeedImagePlaceholder"
        const val NoCookie = 0
        val nextCookie = AtomicInteger()
        // The images shown so far in this process.
        val shownCount = AtomicInteger()
    }
}
