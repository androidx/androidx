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

package androidx.compose.integration.hero.socialfeed.macrobenchmark.target

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.integration.hero.socialfeed.implementation.hosts.SocialFeedLazyColumn
import androidx.core.view.WindowCompat

/**
 * Shows the social feed in a LazyColumn. With the `CACHE_WINDOW` extra of the intent that started
 * it, the LazyColumn prefetches a whole viewport ahead of the scroll instead of its default window.
 */
class SocialFeedLazyColumnActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        val feed = createSocialFeed()
        val cacheWindow =
            if (intent.getBooleanExtra("CACHE_WINDOW", false)) {
                LazyLayoutCacheWindow(aheadFraction = 1f)
            } else {
                null
            }
        setContent { SocialFeedLazyColumn(feed, cacheWindow) }
    }
}
