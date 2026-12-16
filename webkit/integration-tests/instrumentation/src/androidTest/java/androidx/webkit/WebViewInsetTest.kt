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

import android.os.SystemClock
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.webkit.test.common.WebkitUtils
import java.util.concurrent.Callable
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [WebViewCompat.setInset]. */
@MediumTest
@RunWith(AndroidJUnit4::class)
@OptIn(WebViewCompat.ExperimentalInset::class)
class WebViewInsetTest {

    private lateinit var scenario: ActivityScenario<WebViewTestActivity>
    private lateinit var webView: WebView

    @Before
    fun setUp() {
        WebkitUtils.checkFeature(WebViewFeature.INSET_EXPERIMENTAL_V1)
        scenario = ActivityScenario.launch(WebViewTestActivity::class.java)
        scenario.onActivity { activity ->
            webView = activity.webView
            webView.settings.javaScriptEnabled = true
        }
    }

    @After
    fun tearDown() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun pageIsLaidOutBelowBar() {
        val viewHeight = waitForHeight()
        val barHeight = viewHeight / 8

        setTopInset(visualInset = barHeight, layoutInset = barHeight)
        loadPage()

        waitForInnerHeight(viewHeight - barHeight)
    }

    @Test
    fun movingBarDoesNotLayOutPage() {
        val viewHeight = waitForHeight()
        val barHeight = viewHeight / 8

        setTopInset(visualInset = barHeight, layoutInset = barHeight)
        loadPage()
        waitForInnerHeight(viewHeight - barHeight)

        setTopInset(visualInset = 0, layoutInset = barHeight)
        waitForVisibleHeight(viewHeight)
        assertEquals(
            (viewHeight - barHeight).toFloat(),
            evaluatePx("window.innerHeight").toFloat(),
            ROUNDING_TOLERANCE_PX.toFloat(),
        )
    }

    @Test
    fun pageIsLaidOutForWholeViewOnceBarIsHidden() {
        val viewHeight = waitForHeight()
        val barHeight = viewHeight / 8

        setTopInset(visualInset = barHeight, layoutInset = barHeight)
        loadPage()
        waitForInnerHeight(viewHeight - barHeight)

        setTopInset(visualInset = 0, layoutInset = 0)
        waitForInnerHeight(viewHeight)

        setTopInset(visualInset = barHeight, layoutInset = barHeight)
        waitForInnerHeight(viewHeight - barHeight)
    }

    @Test
    fun negativeInsetsAreRejected() {
        val barHeight = waitForHeight() / 8

        assertThrows(IllegalArgumentException::class.java) {
            setTopInset(visualInset = -barHeight, layoutInset = barHeight)
        }
        assertThrows(IllegalArgumentException::class.java) {
            setTopInset(visualInset = barHeight, layoutInset = -barHeight)
        }
    }

    private fun setTopInset(visualInset: Int, layoutInset: Int) {
        WebkitUtils.onMainThreadSync {
            WebViewCompat.setInset(
                webView,
                WebViewCompat.INSET_TYPE_TOP,
                visualInset,
                layoutInset,
            )
        }
    }

    private fun loadPage() {
        val pageFinished =
            WebkitUtils.callbackToFuture<Unit, Throwable> { receiver ->
                WebkitUtils.onMainThreadSync {
                    webView.webViewClient =
                        object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                receiver.onResult(Unit)
                            }
                        }
                    webView.loadDataWithBaseURL(
                        "https://example.com/",
                        PAGE,
                        "text/html",
                        "utf-8",
                        null,
                    )
                }
            }
        WebkitUtils.waitForFuture(pageFinished)
    }

    private fun waitForHeight(): Int {
        var height = 0
        pollUntil("WebView laid out") {
            height = WebkitUtils.onMainThreadSync(Callable { webView.height })
            height > 0
        }
        return height
    }

    private fun waitForInnerHeight(expected: Int) {
        waitForPagePixels("window.innerHeight", expected)
    }

    private fun waitForVisibleHeight(expected: Int) {
        waitForPagePixels("window.visualViewport.height", expected)
    }

    private fun waitForPagePixels(cssLength: String, expected: Int) {
        var value = 0
        try {
            pollUntil("$cssLength of $expected px") {
                value = evaluatePx(cssLength)
                abs(value - expected) <= ROUNDING_TOLERANCE_PX
            }
        } catch (e: AssertionError) {
            throw AssertionError("${e.message}, last value was $value px", e)
        }
    }

    private fun evaluatePx(cssLength: String): Int {
        val result =
            WebkitUtils.callbackToFuture<String, Throwable> { receiver ->
                WebkitUtils.onMainThreadSync {
                    webView.evaluateJavascript("Math.round($cssLength * window.devicePixelRatio)") {
                        receiver.onResult(it)
                    }
                }
            }
        return WebkitUtils.waitForFuture(result).toIntOrNull() ?: 0
    }

    private fun pollUntil(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + POLL_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        if (!condition()) {
            throw AssertionError("Timed out waiting for: $description")
        }
    }

    companion object {
        private const val ROUNDING_TOLERANCE_PX = 4
        private const val POLL_TIMEOUT_MS = 5_000L
        private const val POLL_INTERVAL_MS = 25L

        private const val PAGE =
            """
            <!DOCTYPE html>
            <html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>body { margin: 0; } div { height: 10000px; }</style>
            </head><body><div></div></body></html>
            """
    }
}
