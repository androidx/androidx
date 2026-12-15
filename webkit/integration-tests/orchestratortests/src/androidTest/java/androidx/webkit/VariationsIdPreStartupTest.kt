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
import androidx.webkit.internal.VariationsIdBuffer
import androidx.webkit.test.common.WebViewOnUiThread
import androidx.webkit.test.common.WebkitUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Orchestrator pre-startup tests for [WebViewCompat.addVariationsId].
 *
 * Runs via AndroidX Test Orchestrator so each test begins before WebView is loaded into the
 * process.
 */
@MediumTest
@RunWith(AndroidJUnit4::class)
@OptIn(WebViewCompat.ExperimentalVariations::class)
class VariationsIdPreStartupTest {

    @Before
    fun setUp() {
        Assume.assumeFalse(
            "WebView should not be loaded before VariationsIdPreStartupTest tests run",
            webViewCurrentlyLoaded(),
        )
    }

    @Test
    fun addVariationsId_preStartupDoesNotLoadWebView() {
        WebkitUtils.onMainThreadSync {
            WebViewCompat.addVariationsId(100)
            WebViewCompat.addVariationsId(100)
        }

        val handlerThread = HandlerThread("VariationsIdPreStartupLooper")
        handlerThread.start()
        try {
            val looperLatch = CountDownLatch(1)
            Handler(handlerThread.looper).post {
                WebViewCompat.addVariationsId(101)
                looperLatch.countDown()
            }
            assertTrue(looperLatch.await(WebkitUtils.TEST_TIMEOUT_MS, TimeUnit.MILLISECONDS))
        } finally {
            handlerThread.quitSafely()
            handlerThread.join()
        }

        val plainThread = thread { WebViewCompat.addVariationsId(102) }
        plainThread.join()

        assertFalse(webViewCurrentlyLoaded())
        assertFalse(VariationsIdBuffer.hasConsumerForTesting())
    }

    @Test
    fun addVariationsId_preStartupAndPostStartupWithWebView_doesNotCrash() {
        WebViewCompat.addVariationsId(200)
        WebViewCompat.addVariationsId(201)
        WebViewCompat.addVariationsId(200)

        assertFalse(webViewCurrentlyLoaded())
        assertFalse(VariationsIdBuffer.hasConsumerForTesting())

        WebViewOnUiThread().use {
            assertTrue(webViewCurrentlyLoaded())
            WebViewCompat.addVariationsId(202)
        }
    }

    private companion object {
        fun webViewCurrentlyLoaded(): Boolean =
            try {
                val webViewFactoryClass = Class.forName("android.webkit.WebViewFactory")
                val providerInstanceField =
                    webViewFactoryClass.getDeclaredField("sProviderInstance")
                providerInstanceField.isAccessible = true
                providerInstanceField.get(null) != null
            } catch (e: Exception) {
                false
            }
    }
}
