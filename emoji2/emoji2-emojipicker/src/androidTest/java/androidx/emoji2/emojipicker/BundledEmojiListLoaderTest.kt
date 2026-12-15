/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.emoji2.emojipicker

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import androidx.emoji2.emojipicker.utils.FileCache
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@SmallTest
class BundledEmojiListLoaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun testGetCategorizedEmojiData_loaded_writeToCache() = runBlocking {
        // delete cache dir first
        val fileCache = FileCache.getInstance(context)
        fileCache.emojiPickerCacheDir.deleteRecursively()
        assertFalse(fileCache.emojiPickerCacheDir.exists())

        BundledEmojiListLoader.load(context)
        val result = BundledEmojiListLoader.getCategorizedEmojiData()
        assertTrue(result.isNotEmpty())

        // emoji_picker/osVersion|appVersion/ folder should be created
        val propertyFolder = fileCache.emojiPickerCacheDir.listFiles()!![0]
        assertTrue(propertyFolder!!.isDirectory)

        // Number of cache files should match the size of categorizedEmojiData
        val cacheFiles = propertyFolder.listFiles()
        assertTrue(cacheFiles!!.size == result.size)
    }

    @Test
    fun testGetCategorizedEmojiData_loaded_readFromCache() = runBlocking {
        // delete cache and load again
        val fileCache = FileCache.getInstance(context)
        fileCache.emojiPickerCacheDir.deleteRecursively()
        BundledEmojiListLoader.load(context)

        val cacheFileName = fileCache.emojiPickerCacheDir.listFiles()!![0].listFiles()!![0].name
        val emptyDefaultValue = listOf<EmojiViewItem>()
        // Read from cache instead of using default value
        var output = fileCache.getOrPut(cacheFileName) { emptyDefaultValue }
        assertTrue(output.isNotEmpty())

        // Remove cache, write default value to cache
        fileCache.emojiPickerCacheDir.deleteRecursively()
        output = fileCache.getOrPut(cacheFileName) { emptyDefaultValue }
        assertTrue(output.isEmpty())
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testGetEmojiVariantsLookup_loaded() = runBlocking {
        // delete cache and load again
        FileCache.getInstance(context).emojiPickerCacheDir.deleteRecursively()
        BundledEmojiListLoader.load(context)
        val result = BundledEmojiListLoader.getEmojiVariantsLookup()

        // 👃 has variants (👃,👃,👃🏻,👃🏼,👃🏽,👃🏾,👃🏿)
        assertTrue(result["\uD83D\uDC43"]!!.contains("\uD83D\uDC43\uD83C\uDFFD"))
        // 😀 has no variant
        assertFalse(result.containsKey("\uD83D\uDE00"))
    }

    @Test
    fun testLoad_emojiCompatLoadedDuringLoad_cachedAsLoadedWithoutEmojiCompat() = runBlocking {
        val fileCache = FileCache.getInstance(context)
        fileCache.emojiPickerCacheDir.deleteRecursively()
        val savedEmojiCompatLoaded = EmojiPickerView.emojiCompatLoaded
        EmojiPickerView.emojiCompatLoaded = false
        try {
            // EmojiCompat finishes loading while the first category is being loaded.
            val loadingContext =
                RawResourceObservingContext(context) { EmojiPickerView.emojiCompatLoaded = true }

            BundledEmojiListLoader.load(loadingContext)

            assertTrue(EmojiPickerView.emojiCompatLoaded)
            val cacheFileNames =
                fileCache.emojiPickerCacheDir.listFiles()!![0].listFiles()!!.map { it.name }
            assertEquals(BundledEmojiListLoader.getCategorizedEmojiData().size, cacheFileNames.size)
            // The load started without EmojiCompat, so none of it may be cached as loaded with it.
            assertEquals(
                emptyList<String>(),
                cacheFileNames.filter { it.startsWith("emoji.v1.1.") },
            )
        } finally {
            EmojiPickerView.emojiCompatLoaded = savedEmojiCompatLoaded
        }
    }

    @Test
    fun testParseCategoryLines_clearsSingleItemVariantList() {
        val lines =
            sequenceOf(
                // Only base is renderable -> variants should be cleared instead of [base]
                "🤼,🤼,🤼🏻,🤼🏼",
                // Multiple variants renderable -> variants should be preserved
                "👃,👃,👃🏻,👃🏼",
                // Nothing renderable -> row should be omitted
                "unrenderable1,unrenderable2",
            )
        val renderable = setOf("🤼", "👃", "👃🏻")

        val result = BundledEmojiListLoader.parseCategoryLines(lines) { it in renderable }

        assertEquals(
            listOf(
                "🤼" to emptyList(),
                "👃" to listOf("👃", "👃🏻"),
            ),
            result.map { it.emoji to it.variants },
        )
    }

    @Test
    fun testFileCache_readFrom_clearsSingleItemVariantList() {
        val fileCache = FileCache.getInstance(context)
        fileCache.emojiPickerCacheDir.deleteRecursively()

        // Write a cache entry with a single-item variant list (simulating a stale cache file)
        fileCache.getOrPut("stale_cache_test") {
            listOf(
                EmojiViewItem("🤼", listOf("🤼")),
                EmojiViewItem("👃", listOf("👃", "👃🏻")),
            )
        }

        val cached = fileCache.getOrPut("stale_cache_test") { emptyList() }
        assertEquals(
            listOf(
                "🤼" to emptyList(),
                "👃" to listOf("👃", "👃🏻"),
            ),
            cached.map { it.emoji to it.variants },
        )
    }

    /** A [Context] that calls [onOpenRawResource] before each raw resource is opened. */
    private class RawResourceObservingContext(base: Context, onOpenRawResource: () -> Unit) :
        ContextWrapper(base) {
        @Suppress("DEPRECATION") // There is no other way to observe reads of Resources.
        private val observingResources =
            object :
                Resources(
                    base.assets,
                    base.resources.displayMetrics,
                    base.resources.configuration,
                ) {
                override fun openRawResource(id: Int): InputStream {
                    onOpenRawResource()
                    return super.openRawResource(id)
                }
            }

        override fun getResources(): Resources = observingResources
    }
}
