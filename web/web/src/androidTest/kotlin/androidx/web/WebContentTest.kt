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

package androidx.web

import android.content.ComponentCallbacks
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.Function
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.chromium.support_lib_boundary.web.WebContentBoundaryInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class WebContentTest {

    @Before
    fun setUp() {
        assumeTrue(WebFeature.isFeatureSupported(WebFeature.WEB_CONTENT))
    }

    @Test
    fun testRetainsUrlOnReattach() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val detachedView = webContent.attach(activity, ::WebContentView)
                val testUrl = "about:blank"
                assertNotEquals(testUrl, detachedView.url)
                detachedView.loadUrl(testUrl)

                webContent.detach()

                detachedView.loadUrl("https://www.google.com")

                val reattachedView = webContent.attach(activity, ::WebContentView)
                assertEquals(testUrl, reattachedView.url)
            }
        }
    }

    @Test
    fun testPreservesWebViewClientOnReattachAndAllowsOverride() {
        var client1Count = 0
        var client2Count = 0
        var onPageFinishedCallback: (() -> Unit)? = null

        val client1 = OnPageFinishedClient {
            client1Count++
            onPageFinishedCallback?.invoke()
        }
        val client2 = OnPageFinishedClient {
            client2Count++
            onPageFinishedCallback?.invoke()
        }

        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.runOnActivityAndWait { activity, done ->
                onPageFinishedCallback = done
                val view = webContent.attach(activity, ::WebContentView)
                view.webViewClient = client1
                view.loadUrl("about:blank")
            }
            assertEquals(1, client1Count)

            scenario.onActivity { webContent.detach() }

            scenario.runOnActivityAndWait { activity, done ->
                onPageFinishedCallback = done
                val view = webContent.attach(activity, ::WebContentView)
                view.loadUrl("data:text/html,<html><body>ClientTest1</body></html>")
            }
            assertEquals(2, client1Count)
            assertEquals(0, client2Count)

            scenario.runOnActivityAndWait { activity, done ->
                onPageFinishedCallback = done
                val view = webContent.attach(activity, ::WebContentView)
                view.webViewClient = client2
                view.loadUrl("data:text/html,<html><body>ClientTest2</body></html>")
            }
            assertEquals(2, client1Count)
            assertEquals(1, client2Count)
        }
    }

    @Test
    fun testRestoresScrollPositionOnReattach() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.runOnActivityAndWait { activity, done ->
                val view = webContent.attach(activity, ::WebContentView)
                view.webViewClient = OnPageFinishedClient(done)
                val html =
                    "<html><body style='width:2000px; height:2000px;'><p>Scroll Test</p></body></html>"
                view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }

            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                view.scrollTo(100, 200)
                assertEquals(100, view.scrollX)
                assertEquals(200, view.scrollY)
                webContent.detach()
            }

            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                assertEquals(100, view.scrollX)
                assertEquals(200, view.scrollY)
            }
        }
    }

    @Test
    fun testPreservesJavaScriptStateOnReattach() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.runOnActivityAndWait { activity, done ->
                val view = webContent.attach(activity, ::WebContentView)
                view.settings.javaScriptEnabled = true
                view.webViewClient = OnPageFinishedClient(done)
                view.loadUrl("about:blank")
            }

            scenario.runOnActivityAndWait { activity, done ->
                val view = webContent.attach(activity, ::WebContentView)
                view.settings.javaScriptEnabled = true
                view.evaluateJavascript("window.myTestVar = 'persisted_js_data';") { done() }
            }

            scenario.onActivity { webContent.detach() }

            lateinit var evaluatedValue: String
            scenario.runOnActivityAndWait { activity, done ->
                val view = webContent.attach(activity, ::WebContentView)
                view.settings.javaScriptEnabled = true
                view.evaluateJavascript("window.myTestVar") { result ->
                    evaluatedValue = result
                    done()
                }
            }

            assertEquals("\"persisted_js_data\"", evaluatedValue)
        }
    }

    @Test
    fun testPreservesStateOnCrossActivityReattach() {
        WebContent().use { webContent ->
            launch<TestActivity>().use { scenario ->
                lateinit var view: WebContentView
                scenario.runOnActivityAndWait { activity, done ->
                    view = webContent.attach(activity, ::WebContentView)
                    view.settings.javaScriptEnabled = true

                    view.addJavascriptInterface(TestObject(), "injectedObject")
                    view.webViewClient = OnPageFinishedClient(done)
                    view.loadUrl("data:text/html,<html><body>Page 1</body></html>")
                }

                scenario.runOnActivityAndWait { _, done ->
                    view.webViewClient = OnPageFinishedClient(done)
                    val html = "<html><body>Page 2</body></html>"
                    view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                }

                scenario.runOnActivityAndWait { _, done ->
                    view.evaluateJavascript("window.transferTestVar = 'transferred_state';") {
                        done()
                    }
                }

                scenario.onActivity { webContent.detach() }
            }

            launch<TestActivity2>().use { scenario ->
                lateinit var view: WebContentView
                var transferVar: String? = null
                var injectedVar: String? = null

                scenario.runOnActivityAndWait { activity, done ->
                    view = webContent.attach(activity, ::WebContentView)

                    assertTrue(view.canGoBack())
                    val history = view.copyBackForwardList()
                    assertNotNull(history)
                    assertEquals(2, history.size)
                    assertEquals(1, history.currentIndex)

                    view.evaluateJavascript("window.transferTestVar") { r1 ->
                        transferVar = r1
                        view.evaluateJavascript("window.injectedObject.someMethod()") { r2 ->
                            injectedVar = r2
                            done()
                        }
                    }
                }

                assertEquals("\"transferred_state\"", transferVar)
                assertEquals("\"injected_success\"", injectedVar)
            }
        }
    }

    @Test
    fun testPreservesJavascriptInterfaceOnReattachAndReload() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.runOnActivityAndWait { activity, done ->
                val view = webContent.attach(activity, ::WebContentView)
                view.settings.javaScriptEnabled = true
                view.addJavascriptInterface(TestObject(), "injectedObject")
                view.webViewClient = OnPageFinishedClient(done)
                view.loadUrl("data:text/html,<html><body>Page</body></html>")
            }

            scenario.onActivity { webContent.detach() }

            lateinit var view: WebContentView
            scenario.runOnActivityAndWait { activity, done ->
                view = webContent.attach(activity, ::WebContentView)
                view.webViewClient = OnPageFinishedClient(done)
                view.reload()
            }

            var result: String? = null
            scenario.runOnActivityAndWait { _, done ->
                view.evaluateJavascript("window.injectedObject.someMethod()") {
                    result = it
                    done()
                }
            }
            assertEquals("\"injected_success\"", result)
        }
    }

    @Test
    fun testAttachesWithContextThemeWrapper() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val themedContext = ContextThemeWrapper(activity, android.R.style.Theme_Material)
                val view = webContent.attach(themedContext, ::WebContentView)
                assertNotNull(view)
                webContent.detach()
            }
        }
    }

    @Test
    fun testAttach_afterClose_throwsIllegalStateException() {
        val webContent = WebContent()
        webContent.close()

        launch<TestActivity>().use { scenario ->
            scenario.onActivity { activity ->
                assertThrows(IllegalStateException::class.java) {
                    webContent.attach(activity, ::WebContentView)
                }
            }
        }
    }

    @Test
    fun testPreservesWebSettingsOnReattach() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val view1 = webContent.attach(activity, ::WebContentView)
                view1.settings.javaScriptEnabled = true
                view1.settings.domStorageEnabled = true
                view1.settings.userAgentString = "CustomTestUserAgent/1.0"
                webContent.detach()
            }

            scenario.onActivity { activity ->
                val view2 = webContent.attach(activity, ::WebContentView)
                assertTrue(view2.settings.javaScriptEnabled)
                assertTrue(view2.settings.domStorageEnabled)
                assertEquals("CustomTestUserAgent/1.0", view2.settings.userAgentString)
                webContent.detach()
            }
        }
    }

    @Test
    fun testPreservesWebChromeClientOnReattach() {
        var chromeClientCalled = false
        val chromeClient =
            object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    chromeClientCalled = true
                }
            }

        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                view.webChromeClient = chromeClient
                webContent.detach()
            }

            scenario.runOnActivityAndWait { activity, done ->
                val view2 = webContent.attach(activity, ::WebContentView)
                view2.webViewClient = OnPageFinishedClient(done)
                val html = "<html><head><title>TitleTest</title></head><body>Hello</body></html>"
                view2.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }

            assertTrue(chromeClientCalled)
            scenario.onActivity { webContent.detach() }
        }
    }

    @Test
    fun testSupportsMultipleAttachesWithoutDetach() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val view1 = webContent.attach(activity, ::WebContentView)
                view1.loadUrl("about:blank")
                val view2 = webContent.attach(activity, ::WebContentView)
                assertNotNull(view2)
                assertEquals("about:blank", view2.url)
                val view3 = webContent.attach(activity, ::WebContentView)
                assertNotNull(view3)
                assertEquals("about:blank", view3.url)
                webContent.detach()
            }
        }
    }

    @Test
    fun testDetach_whileViewAttachedToWindow_throwsIllegalStateException() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.runOnActivityAndWait { activity, done ->
                val view = webContent.attachToActivity(activity)
                assertThrows(IllegalStateException::class.java) { webContent.detach() }
                (view.parent as? ViewGroup)?.removeView(view)
                webContent.detach()
                done()
            }
        }
    }

    @Test
    fun testOperationsOnDetachedView_doNotCorruptState() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            lateinit var oldView: WebContentView
            scenario.onActivity { activity ->
                oldView = webContent.attach(activity, ::WebContentView)
                oldView.loadUrl("about:blank")
                webContent.detach()
            }

            scenario.onActivity {
                oldView.loadUrl("https://www.google.com")
                oldView.evaluateJavascript("1+1") {}
                oldView.goBack()
                oldView.reload()
                oldView.stopLoading()
            }

            scenario.onActivity { activity ->
                val newView = webContent.attach(activity, ::WebContentView)
                assertEquals("about:blank", newView.url)
                webContent.detach()
            }
        }
    }

    @Test
    fun testHandlesRapidAttachDetach() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                for (i in 1..50) {
                    val view = webContent.attach(activity, ::WebContentView)
                    if (i % 2 == 0) {
                        view.scrollTo(i * 10, i * 10)
                    }
                    webContent.detach()
                }
            }
        }
    }

    @Test
    fun testDetachedView_handlesJavascriptExecution() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            lateinit var view: WebContentView
            scenario.onActivity { activity ->
                view = webContent.attach(activity, ::WebContentView)
                view.settings.javaScriptEnabled = true
                webContent.detach()
            }

            scenario.onActivity {
                view.evaluateJavascript("console.log('Detached context test');") {}
                view.evaluateJavascript("alert('Test Alert');") {}
            }
        }
    }

    @Test
    fun testPreservesTypedInputAcrossReattach() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            lateinit var view: WebContentView
            scenario.runOnActivityAndWait { activity, done ->
                view = webContent.attachToActivity(activity)
                view.settings.javaScriptEnabled = true
                view.webViewClient = OnPageFinishedClient(done)
                val html =
                    """
                    <html>
                    <head>
                    <style>
                    html, body { width: 100%; height: 100%; margin: 0; padding: 0; }
                    input { width: 100%; height: 100%; box-sizing: border-box; }
                    </style>
                    </head>
                    <body>
                    <input type='text' id='input' value='' />
                    </body>
                    </html>
                    """
                        .trimIndent()
                view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }

            scenario.onActivity { webContent.detachFromView(view) }

            val inputConnectionLatch = CountDownLatch(1)
            scenario.runOnActivityAndWait { activity, done ->
                view =
                    webContent.attachToActivity(activity) { ctx ->
                        TestWebContentView(ctx).apply {
                            onCreateInputConnectionCallback = {
                                inputConnectionLatch.countDown()
                            }
                        }
                    }
                view.requestFocus()
                view.evaluateJavascript("document.getElementById('input').focus();") { done() }
            }
            instrumentation.waitForIdleSync()

            assertTrue(
                "Timed out waiting for input connection",
                inputConnectionLatch.await(2, TimeUnit.SECONDS),
            )

            val testView = view as TestWebContentView
            scenario.runOnActivityAndWait { _, done ->
                val ic = testView.inputConnection
                assertNotNull("InputConnection should not be null", ic)
                ic!!.commitText("hello", 1)
                done()
            }
            instrumentation.waitForIdleSync()

            scenario.onActivity { webContent.detachFromView(view) }

            var result = ""
            scenario.runOnActivityAndWait { activity, done ->
                view = webContent.attachToActivity(activity)
                view.evaluateJavascript("document.getElementById('input').value") {
                    result = it
                    done()
                }
            }
            assertEquals("\"hello\"", result)
        }
    }

    @Test
    fun testAttach_withViewNotCreatedFromProvidedContext_throwsException() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val externalView = WebContentView(activity)
                assertThrows(IllegalStateException::class.java) {
                    webContent.attach(activity) { _ -> externalView }
                }
            }
        }
    }

    @Test
    fun testHandlesInFlightNavigationOnReattach() {
        WebContent().use { webContent ->
            val latch = CountDownLatch(1)
            launch<TestActivity>().use { scenario ->
                scenario.onActivity { activity ->
                    val view = webContent.attach(activity, ::WebContentView)
                    view.webViewClient = OnPageFinishedClient { latch.countDown() }
                    view.loadUrl("data:text/html,<html><body>Inflight</body></html>")
                    webContent.detach()
                }
            }

            launch<TestActivity2>().use { scenario ->
                scenario.onActivity { activity -> webContent.attach(activity, ::WebContentView) }
            }

            assertTrue(latch.await(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun testAllowsGarbageCollectionOfOldActivity() {
        assertAllowsGarbageCollectionOfOldActivity(
            useMutableContextWrapper = true,
            retainDetachedView = true,
        )
    }

    @Test
    fun testAllowsGarbageCollectionOfOldActivity_withoutMutableContextWrapper() {
        assertAllowsGarbageCollectionOfOldActivity(useMutableContextWrapper = false)
    }

    @Test
    fun testCloseWhileRetainingViewAllowsGarbageCollectionOfActivity() {
        var weakActivity: WeakReference<TestActivity>? = null
        var retainedView: WebContentView? = null

        val webContent = WebContent()
        launch<TestActivity>().use { scenario ->
            scenario.onActivity { activity ->
                retainedView = webContent.attach(activity, ::WebContentView)
                weakActivity = WeakReference(activity)
            }
            scenario.onActivity { webContent.close() }
        }

        runBlocking {
            withTimeout(5.seconds) {
                while (weakActivity?.get() != null) {
                    Runtime.getRuntime().gc()
                    delay(100.milliseconds)
                }
            }
        }
        assertNull(weakActivity?.get())
        assertNotNull(retainedView)
    }

    private fun assertAllowsGarbageCollectionOfOldActivity(
        useMutableContextWrapper: Boolean,
        retainDetachedView: Boolean = false,
    ) {
        var weakActivity: WeakReference<TestActivity>? = null
        var retainedView: WebContentView? = null

        WebContent { this.useMutableContextWrapper = useMutableContextWrapper }
            .use { webContent ->
                launch<TestActivity>().use { scenario ->
                    scenario.onActivity { activity ->
                        val view = webContent.attach(activity, ::WebContentView)
                        if (retainDetachedView) retainedView = view
                        weakActivity = WeakReference(activity)
                    }
                    scenario.onActivity { webContent.detach() }
                }

                launch<TestActivity2>().use { scenario ->
                    scenario.onActivity { activity ->
                        webContent.attach(activity, ::WebContentView)
                    }
                }

                runBlocking {
                    withTimeout(5.seconds) {
                        while (weakActivity?.get() != null) {
                            Runtime.getRuntime().gc()
                            delay(100.milliseconds)
                        }
                    }
                }
                assertNull(weakActivity?.get())
                if (retainDetachedView) assertNotNull(retainedView)
            }
    }

    @Test
    fun testCloseUnregistersActivityComponentCallbacks() {
        launch<TestActivity>().use { scenario ->
            val activeCallbacks = mutableSetOf<ComponentCallbacks>()
            val webContent = WebContent()
            scenario.onActivity { activity ->
                val trackingContext =
                    object : ContextWrapper(activity) {
                        override fun registerComponentCallbacks(callback: ComponentCallbacks) {
                            activeCallbacks.add(callback)
                            super.registerComponentCallbacks(callback)
                        }

                        override fun unregisterComponentCallbacks(callback: ComponentCallbacks) {
                            activeCallbacks.remove(callback)
                            super.unregisterComponentCallbacks(callback)
                        }
                    }
                val view = webContent.attach(trackingContext, ::WebContentView)
                activity.setContentView(
                    view,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { webContent.close() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                assertTrue(
                    "ComponentCallbacks still registered after close: $activeCallbacks",
                    activeCallbacks.isEmpty(),
                )
            }
        }
    }

    @Test
    fun testDestroyingOldViewDoesNotCorruptState() {
        WebContent().use { webContent ->
            lateinit var oldView: WebContentView
            launch<TestActivity>().use { scenario ->
                scenario.runOnActivityAndWait { activity, done ->
                    oldView = webContent.attach(activity, ::WebContentView)
                    oldView.settings.javaScriptEnabled = true
                    oldView.webViewClient = OnPageFinishedClient(done)
                    oldView.loadUrl("about:blank")
                }
                scenario.onActivity {
                    oldView.evaluateJavascript("window.testState = 'intact';", null)
                    webContent.detach()
                    oldView.destroy()
                }
            }

            launch<TestActivity2>().use { scenario ->
                scenario.runOnActivityAndWait { activity, done ->
                    val newView = webContent.attach(activity, ::WebContentView)
                    newView.evaluateJavascript("window.testState") { result ->
                        assertEquals("\"intact\"", result)
                        done()
                    }
                }
            }
        }
    }

    @Test
    fun testIsolatesStateForMultipleInstances() {
        using(WebContent(), WebContent(), launch<TestActivity>()) { content1, content2, scenario ->
            lateinit var view1: WebContentView
            lateinit var view2: WebContentView

            scenario.runOnActivityAndWait { activity, done ->
                view1 = content1.attach(activity, ::WebContentView)
                view2 = content2.attach(activity, ::WebContentView)

                view1.settings.javaScriptEnabled = true
                view2.settings.javaScriptEnabled = true

                var loaded = 0
                val pageFinished = {
                    loaded++
                    if (loaded == 2) done()
                }

                view1.webViewClient = OnPageFinishedClient(pageFinished)
                view2.webViewClient = OnPageFinishedClient(pageFinished)

                view1.loadUrl("about:blank")
                view2.loadUrl("data:text/html,<html></html>")
            }

            scenario.runOnActivityAndWait { _, done ->
                view1.evaluateJavascript("window.id = 'content1';") {
                    view2.evaluateJavascript("window.id = 'content2';") { done() }
                }
            }

            scenario.onActivity {
                content1.detach()
                content2.detach()
            }

            var result1: String? = null
            var result2: String? = null
            scenario.runOnActivityAndWait { activity, done ->
                val newView1 = content2.attach(activity, ::WebContentView)
                val newView2 = content1.attach(activity, ::WebContentView)

                newView1.evaluateJavascript("window.id") { r1 ->
                    result1 = r1
                    newView2.evaluateJavascript("window.id") { r2 ->
                        result2 = r2
                        done()
                    }
                }
            }

            assertEquals("\"content2\"", result1)
            assertEquals("\"content1\"", result2)
        }
    }

    @Test
    fun testInitialUrlLoadsOnFirstAttach() {
        using(WebContent(initialUrl = INITIAL_URL), launch<TestActivity>()) { webContent, scenario
            ->
            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                assertEquals(INITIAL_URL, view.url)
            }
        }
    }

    @Test
    fun testInitialUrlFromBuilderLoadsOnFirstAttach() {
        val content = WebContent.Builder().setInitialUrl(INITIAL_URL).build()
        using(content, launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                assertEquals(INITIAL_URL, view.url)
            }
        }
    }

    @Test
    fun testNoInitialUrlLoadsNothing() {
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                assertNull(view.url)
            }
        }
    }

    @Test
    fun testInitialUrlNotReloadedOnReattach() {
        using(WebContent(initialUrl = INITIAL_URL), launch<TestActivity>()) { webContent, scenario
            ->
            scenario.onActivity { activity ->
                val view = webContent.attach(activity, ::WebContentView)
                view.loadUrl(OTHER_URL)
                webContent.detach()

                val reattachedView = webContent.attach(activity, ::WebContentView)
                assertEquals(OTHER_URL, reattachedView.url)
            }
        }
    }

    @Test
    fun testInitialUrlSkippedWhenFactoryNavigates() {
        using(WebContent(initialUrl = INITIAL_URL), launch<TestActivity>()) { webContent, scenario
            ->
            scenario.onActivity { activity ->
                val view =
                    webContent.attach(activity) { context ->
                        WebContentView(context).apply { loadUrl(OTHER_URL) }
                    }
                assertEquals(OTHER_URL, view.url)
                webContent.detach()

                val reattachedView = webContent.attach(activity, ::WebContentView)
                assertEquals(OTHER_URL, reattachedView.url)
            }
        }
    }

    @Test
    fun testInitialUrlSkippedWhenFactoryRestoresState() {
        val savedState = Bundle()
        using(WebContent(), launch<TestActivity>()) { webContent, scenario ->
            lateinit var view: WebContentView
            scenario.runOnActivityAndWait { activity, done ->
                view = webContent.attach(activity, ::WebContentView)
                view.webViewClient = OnPageFinishedClient(done)
                view.loadUrl(OTHER_URL)
            }
            scenario.onActivity { assertNotNull(view.saveState(savedState)) }
        }

        using(WebContent(initialUrl = INITIAL_URL), launch<TestActivity>()) { webContent, scenario
            ->
            scenario.onActivity { activity ->
                val view =
                    webContent.attach(activity) { context ->
                        WebContentView(context).apply { restoreState(savedState) }
                    }
                assertEquals(OTHER_URL, view.url)
            }
        }
    }

    @Test
    fun testContextCleanupWaitsForFullscreenToExit() {
        val isFullscreen = MutableStateFlow(false)
        val webContent = WebContent(FakeWebContentBoundary(), isFullscreen = isFullscreen)
        launch<TestActivity>().use { scenario ->
            scenario.onActivity { activity ->
                webContent.use { content ->
                    lateinit var attachedContext: ContextWrapper
                    content.attach(activity) { context ->
                        attachedContext = context as ContextWrapper
                        WebContentView(context)
                    }

                    isFullscreen.value = true
                    content.detach()
                    assertSame(activity, attachedContext.baseContext)

                    isFullscreen.value = false
                    assertNotSame(activity, attachedContext.baseContext)
                }
            }
        }
    }

    @Test
    fun testCloseCleansUpDeferredFullscreenContext() {
        val isFullscreen = MutableStateFlow(false)
        val webContent = WebContent(FakeWebContentBoundary(), isFullscreen = isFullscreen)
        launch<TestActivity>().use { scenario ->
            scenario.onActivity { activity ->
                lateinit var attachedContext: ContextWrapper
                webContent.attach(activity) { context ->
                    attachedContext = context as ContextWrapper
                    WebContentView(context)
                }

                isFullscreen.value = true
                webContent.detach()
                assertSame(activity, attachedContext.baseContext)

                webContent.close()
                assertNotSame(activity, attachedContext.baseContext)
            }
        }
    }

    private class FakeWebContentBoundary : WebContentBoundaryInterface {
        private val views = mutableListOf<WebView>()

        override fun <T : WebView> executeViewFactory(
            baseContext: Context,
            factory: Function<Context, T>,
        ): T = factory.apply(baseContext).also(views::add)

        override fun destroy() {
            views.forEach(WebView::destroy)
            views.clear()
        }
    }
}

private const val INITIAL_URL = "about:blank"
private const val OTHER_URL = "data:text/html,other"
