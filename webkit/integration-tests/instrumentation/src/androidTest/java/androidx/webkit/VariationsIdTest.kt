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

package androidx.webkit

import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.webkit.test.common.WebViewOnUiThread
import androidx.webkit.test.common.WebkitUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [WebViewCompat.addVariationsId]. */
@MediumTest
@RunWith(AndroidJUnit4::class)
@OptIn(WebViewCompat.ExperimentalVariations::class)
class VariationsIdTest {
    private lateinit var webViewOnUiThread: WebViewOnUiThread

    @Before
    fun setUp() {
        webViewOnUiThread = WebViewOnUiThread()
    }

    @After
    fun tearDown() {
        webViewOnUiThread.cleanUp()
    }

    @Test
    fun addVariationsId_fromMultipleThreadTypes_doesNotCrash() {
        // @Before initializes WebView, so these calls exercise post-startup behavior.
        // UI thread (including repeated and multiple distinct IDs).
        WebkitUtils.onMainThreadSync {
            WebViewCompat.addVariationsId(100)
            WebViewCompat.addVariationsId(100)
            WebViewCompat.addVariationsId(101)
        }

        // Background thread with a Looper.
        val handlerThread = HandlerThread("VariationsIdLooperThread")
        handlerThread.start()
        try {
            val looperLatch = CountDownLatch(1)
            Handler(handlerThread.looper).post {
                WebViewCompat.addVariationsId(102)
                looperLatch.countDown()
            }
            assertTrue(looperLatch.await(WebkitUtils.TEST_TIMEOUT_MS, TimeUnit.MILLISECONDS))
        } finally {
            handlerThread.quitSafely()
            handlerThread.join()
        }

        // Background thread without a Looper.
        val plainThread = thread {
            WebViewCompat.addVariationsId(103)
            WebViewCompat.addVariationsId(104)
        }
        plainThread.join()
    }
}
