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

import android.webkit.WebBackForwardList
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.webkit.test.common.WebViewOnUiThread
import androidx.webkit.test.common.WebViewOnUiThread.WaitForLoadedClient
import androidx.webkit.test.common.WebkitUtils
import java.util.concurrent.BlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [WebViewCompat.serializeState] and [WebViewCompat.restoreState]. */
@MediumTest
@RunWith(AndroidJUnit4::class)
class WebViewSerializeStateTest {
    private lateinit var webServer: MockWebServer
    private lateinit var webViewOnUiThread: WebViewOnUiThread
    private val otherWebViews = mutableListOf<WebViewOnUiThread>()

    @Before
    fun setUp() {
        WebkitUtils.checkFeature(WebViewFeature.SERIALIZE_STATE)
        webServer = MockWebServer()
        webServer.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    // Each page is titled after its path, e.g. "/page1" is titled "page1".
                    val title = request.path.orEmpty().removePrefix("/")
                    return MockResponse()
                        .setHeader("Content-Type", "text/html")
                        .setBody("<html><head><title>$title</title></head><body></body></html>")
                }
            }
        webServer.start()
        webViewOnUiThread = WebViewOnUiThread()
    }

    @After
    fun tearDown() {
        otherWebViews.forEach { it.cleanUp() }
        if (this::webViewOnUiThread.isInitialized) {
            webViewOnUiThread.cleanUp()
        }
        if (this::webServer.isInitialized) {
            webServer.shutdown()
        }
    }

    @Test
    fun serializeState_returnsNullBeforeAnyNavigation() {
        assertNull(serializeState(webViewOnUiThread))
    }

    @Test
    fun restoreState_restoresSerializedHistory() {
        loadPages("page1", "page2", "page3")
        val state = serializeStateNonNull(webViewOnUiThread)

        val restoredWebView = createWebView()
        assertTrue(restoreState(restoredWebView, state))
        assertHistory(restoredWebView, listOf("page1", "page2", "page3"), currentIndex = 2)
    }

    @Test
    fun restoreState_loadsTheCurrentEntry() {
        loadPages("page1", "page2")
        val state = serializeStateNonNull(webViewOnUiThread)

        val restoredWebView = createWebView()
        val finishedUrls = recordFinishedUrls(restoredWebView)
        assertTrue(restoreState(restoredWebView, state))

        assertEquals(pageUrl("page2"), WebkitUtils.waitForNextQueueElement(finishedUrls))
    }

    @Test
    fun serializeState_canSerializeARestoredWebViewAgain() {
        // A browser tab can be evicted from memory and restored any number of times.
        loadPages("page1", "page2")
        val restoredWebView = createWebView()
        val finishedUrls = recordFinishedUrls(restoredWebView)
        assertTrue(restoreState(restoredWebView, serializeStateNonNull(webViewOnUiThread)))
        assertEquals(pageUrl("page2"), WebkitUtils.waitForNextQueueElement(finishedUrls))

        val state = serializeStateNonNull(restoredWebView)

        val webViewRestoredTwice = createWebView()
        assertTrue(restoreState(webViewRestoredTwice, state))
        assertHistory(webViewRestoredTwice, listOf("page1", "page2"), currentIndex = 1)
    }

    @Test
    fun serializeState_includesForwardHistoryWhenRequested() {
        loadPages("page1", "page2")
        goBack(expectedPage = "page1")

        val state = serializeStateNonNull(webViewOnUiThread, includeForwardState = true)

        val restoredWebView = createWebView()
        assertTrue(restoreState(restoredWebView, state))
        assertHistory(restoredWebView, listOf("page1", "page2"), currentIndex = 0)
    }

    @Test
    fun serializeState_excludesForwardHistoryWhenNotRequested() {
        loadPages("page1", "page2")
        goBack(expectedPage = "page1")

        val state = serializeStateNonNull(webViewOnUiThread, includeForwardState = false)

        val restoredWebView = createWebView()
        assertTrue(restoreState(restoredWebView, state))
        assertHistory(restoredWebView, listOf("page1"), currentIndex = 0)
    }

    @Test
    fun serializeState_dropsOldestEntriesToFitMaxSize() {
        loadPages("page1", "page2", "page3")
        val fullState = serializeStateNonNull(webViewOnUiThread)

        // One byte less than the full state leaves no room for the oldest entry.
        val maxSizeBytes = fullState.size - 1
        val truncatedState = serializeStateNonNull(webViewOnUiThread, maxSizeBytes = maxSizeBytes)
        assertTrue(truncatedState.size <= maxSizeBytes)

        val restoredWebView = createWebView()
        assertTrue(restoreState(restoredWebView, truncatedState))
        assertHistory(restoredWebView, listOf("page2", "page3"), currentIndex = 1)
    }

    @Test
    fun serializeState_returnsNullWhenCurrentEntryDoesNotFitMaxSize() {
        loadPages("page1")

        assertNull(serializeState(webViewOnUiThread, maxSizeBytes = 1))
    }

    @Test
    @Suppress("Range") // Deliberately passes values outside @IntRange(from = 1).
    fun serializeState_throwsForNonPositiveMaxSize() {
        WebkitUtils.onMainThreadSync {
            val webView = webViewOnUiThread.webViewOnCurrentThread
            assertThrows(IllegalArgumentException::class.java) {
                WebViewCompat.serializeState(webView, 0, true)
            }
            assertThrows(IllegalArgumentException::class.java) {
                WebViewCompat.serializeState(webView, -1, true)
            }
        }
    }

    @Test
    fun restoreState_returnsFalseForInvalidStateAndLeavesWebViewUnchanged() {
        loadPages("page1")

        assertFalse(restoreState(webViewOnUiThread, "invalid state".toByteArray()))
        assertFalse(restoreState(webViewOnUiThread, ByteArray(0)))

        assertHistory(webViewOnUiThread, listOf("page1"), currentIndex = 0)
    }

    private fun pageUrl(page: String): String = webServer.url("/$page").toString()

    private fun loadPages(vararg pages: String) {
        pages.forEach { webViewOnUiThread.loadUrlAndWaitForCompletion(pageUrl(it)) }
    }

    /** Creates a WebView that is cleaned up at the end of the test. */
    private fun createWebView(): WebViewOnUiThread =
        WebViewOnUiThread().also { otherWebViews.add(it) }

    /** Returns a queue that receives the URL of every page that [webView] finishes loading. */
    private fun recordFinishedUrls(webView: WebViewOnUiThread): BlockingQueue<String> {
        val finishedUrls = LinkedBlockingQueue<String>()
        webView.setWebViewClient(
            object : WaitForLoadedClient(webView) {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    finishedUrls.add(url.orEmpty())
                }
            }
        )
        return finishedUrls
    }

    /** Navigates [webViewOnUiThread] back in history and waits for [expectedPage] to load. */
    private fun goBack(expectedPage: String) {
        val finishedUrls = recordFinishedUrls(webViewOnUiThread)
        WebkitUtils.onMainThreadSync { webViewOnUiThread.webViewOnCurrentThread.goBack() }
        assertEquals(pageUrl(expectedPage), WebkitUtils.waitForNextQueueElement(finishedUrls))
    }

    private fun serializeState(
        webView: WebViewOnUiThread,
        maxSizeBytes: Int = Int.MAX_VALUE,
        includeForwardState: Boolean = true,
    ): ByteArray? =
        WebkitUtils.onMainThreadSync<ByteArray?> {
            WebViewCompat.serializeState(
                webView.webViewOnCurrentThread,
                maxSizeBytes,
                includeForwardState,
            )
        }

    private fun serializeStateNonNull(
        webView: WebViewOnUiThread,
        maxSizeBytes: Int = Int.MAX_VALUE,
        includeForwardState: Boolean = true,
    ): ByteArray {
        val state = serializeState(webView, maxSizeBytes, includeForwardState)
        assertNotNull("serializeState() returned null", state)
        return state!!
    }

    private fun restoreState(webView: WebViewOnUiThread, state: ByteArray): Boolean =
        WebkitUtils.onMainThreadSync<Boolean> {
            WebViewCompat.restoreState(webView.webViewOnCurrentThread, state)
        }

    /**
     * Asserts that the back/forward list of [webView] consists of [pages] (with the titles that
     * [webServer] gives them) and that its current entry is at [currentIndex].
     */
    private fun assertHistory(webView: WebViewOnUiThread, pages: List<String>, currentIndex: Int) {
        // Build the URLs off the UI thread, as MockWebServer may look up its host name.
        val expectedUrls = pages.map { pageUrl(it) }
        val history =
            WebkitUtils.onMainThreadSync<WebBackForwardList> {
                webView.webViewOnCurrentThread.copyBackForwardList()
            }
        val items = (0 until history.size).map { history.getItemAtIndex(it) }

        assertEquals(expectedUrls, items.map { it.url })
        assertEquals(pages, items.map { it.title })
        assertEquals(currentIndex, history.currentIndex)
    }
}
