/*
 * Copyright 2018 The Android Open Source Project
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

package androidx.webkit.test.common;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.CallSuper;
import androidx.test.core.app.ApplicationProvider;
import androidx.webkit.JavaScriptExecutionWorld;
import androidx.webkit.NavigationParameters;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebChromeClientCompat;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebMessagePortCompat;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewClientCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewRenderProcessClient;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;

/**
 * A wrapper around a WebView instance, to run View methods on the UI thread. This also includes
 * static helper methods related to the UI thread.
 *
 * This should remain functionally equivalent to android.webkit.cts.WebViewOnUiThread.
 * Modifications to this class should be reflected in that class as necessary. See
 * http://go/modifying-webview-cts.
 */
public class WebViewOnUiThread implements AutoCloseable {
    /**
     * The maximum time, in milliseconds (10 seconds) to wait for a load
     * to be triggered.
     */
    private static final long LOAD_TIMEOUT = 10000;

    /**
     * Set to true after onPageFinished is called.
     */
    private boolean mLoaded;

    /**
     * The progress, in percentage, of the page load. Valid values are between
     * 0 and 100.
     */
    private int mProgress;

    /**
     * The WebView that calls will be made on.
     */
    private WebView mWebView;

    /**
     * Whether mWebView is owned by this instance, and should be destroyed in cleanUp.
     */
    private boolean mOwnsWebView;

    /**
     * Optional extra steps to execute during cleanup.
     */
    private Runnable mCleanupTask;

    /**
     * Create a new WebViewOnUiThread that owns its own WebView instance.
     */
    public WebViewOnUiThread() {
        this(createWebView(), true);
    }

    /**
     * Create a new WebViewOnUiThread wrapping the provided {@link WebView}.
     *
     * The caller is responsible for destroying the WebView instance.
     */
    public WebViewOnUiThread(final @NonNull WebView webView) {
        this(webView, false);
    }

    private WebViewOnUiThread(final WebView webView, final boolean ownsWebView) {
        WebkitUtils.onMainThreadSync(() -> {
            mWebView = webView;
            mOwnsWebView = ownsWebView;
            mWebView.setWebViewClient(new WaitForLoadedClient(WebViewOnUiThread.this));
            mWebView.setWebChromeClient(new WaitForProgressClient(WebViewOnUiThread.this));
        });
    }

    @Override
    public void close() throws Exception {
        cleanUp();
    }

    private static class Holder {
        volatile WebView mView;
    }

    public static @NonNull WebView createWebView() {
        final Holder h = new Holder();
        final Context ctx = ApplicationProvider.getApplicationContext();
        WebkitUtils.onMainThreadSync(() -> {
            h.mView = new WebView(ctx);
        });
        return h.mView;
    }

    /**
     * Called after a test is complete and the WebView should be disengaged from
     * the tests.
     *
     * If the associated webview is owned by this object, then it will be destroyed.
     * It is the caller's responsibility to ensure that it has been detached from
     * the view hierarchy, if needed.
     */
    public void cleanUp() {
        if (mCleanupTask != null) {
            mCleanupTask.run();
        }
        WebkitUtils.onMainThreadSync(() -> {
            mWebView.clearHistory();
            mWebView.clearCache(true);
            mWebView.setWebChromeClient(null);
            mWebView.setWebViewClient(null);
            if (mOwnsWebView) {
                mWebView.destroy();
            }
        });
    }

    /**
     * set a task that will be executed before any other cleanup code.
     *
     * The task will be executed on the same thread that executes the cleanup.
     */
    public void setCleanupTask(@Nullable Runnable cleanupTask) {
        mCleanupTask = cleanupTask;
    }

    /**
     * Called from WaitForLoadedClient.
     */
    // TODO(crbug.com/384100250): Refactor this class to not use synchronized methods
    @SuppressWarnings({"EmptyMethod", "BanSynchronizedMethods"})
    synchronized void onPageStarted() {
    }

    /**
     * Called from WaitForLoadedClient, this is used to indicate that
     * the page is loaded, but not drawn yet.
     */
    // TODO(crbug.com/384100250): Refactor this class to not use synchronized methods
    @SuppressWarnings("BanSynchronizedMethods")
    synchronized void onPageFinished() {
        mLoaded = true;
        this.notifyAll();
    }

    /**
     * Called from the WebChrome client, this sets the current progress
     * for a page.
     *
     * @param progress The progress made so far between 0 and 100.
     */
    // TODO(crbug.com/384100250): Refactor this class to not use synchronized methods
    @SuppressWarnings("BanSynchronizedMethods")
    synchronized void onProgressChanged(int progress) {
        mProgress = progress;
        this.notifyAll();
    }

    public static void destroy(final @NonNull WebView webView) {
        WebkitUtils.onMainThreadSync(webView::destroy);
    }

    public void setWebViewClient(final @NonNull WebViewClient webviewClient) {
        setWebViewClient(mWebView, webviewClient);
    }

    public static void setWebViewClient(
            final @NonNull WebView webView, final @NonNull WebViewClient webviewClient) {
        WebkitUtils.onMainThreadSync(() -> webView.setWebViewClient(webviewClient));
    }

    public void setWebChromeClient(final @Nullable WebChromeClient webChromeClient) {
        setWebChromeClient(mWebView, webChromeClient);
    }

    public static void setWebChromeClient(
            final @NonNull WebView webView, final @Nullable WebChromeClient webChromeClient) {
        WebkitUtils.onMainThreadSync(() -> webView.setWebChromeClient(webChromeClient));
    }

    public void setWebViewRenderProcessClient(
            final @NonNull WebViewRenderProcessClient webViewRenderProcessClient) {
        setWebViewRenderProcessClient(mWebView, webViewRenderProcessClient);
    }

    public static void setWebViewRenderProcessClient(
            final @NonNull WebView webView,
            final @NonNull WebViewRenderProcessClient webViewRenderProcessClient) {
        WebkitUtils.onMainThreadSync(() -> WebViewCompat.setWebViewRenderProcessClient(
                webView, webViewRenderProcessClient));
    }

    public void setWebViewRenderProcessClient(
            final @NonNull Executor executor,
            final @NonNull WebViewRenderProcessClient webViewRenderProcessClient) {
        setWebViewRenderProcessClient(mWebView, executor, webViewRenderProcessClient);
    }

    public static void setWebViewRenderProcessClient(
            final @NonNull WebView webView,
            final @NonNull Executor executor,
            final @NonNull WebViewRenderProcessClient webViewRenderProcessClient) {
        WebkitUtils.onMainThreadSync(() -> WebViewCompat.setWebViewRenderProcessClient(
                webView, executor, webViewRenderProcessClient));
    }

    public @Nullable WebViewRenderProcessClient getWebViewRenderProcessClient() {
        return getWebViewRenderProcessClient(mWebView);
    }

    public static @Nullable WebViewRenderProcessClient getWebViewRenderProcessClient(
            final @NonNull WebView webView) {
        return WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.getWebViewRenderProcessClient(webView));
    }

    public WebMessagePortCompat @NonNull [] createWebMessageChannelCompat() {
        return WebkitUtils.onMainThreadSync(() -> WebViewCompat.createWebMessageChannel(mWebView));
    }

    public void postWebMessageCompat(final @NonNull WebMessageCompat message,
            final @NonNull Uri targetOrigin) {
        WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.postWebMessage(mWebView, message, targetOrigin));
    }

    public void addWebMessageListener(@NonNull String jsObjectName,
            @NonNull Set<String> allowedOriginRules,
            final WebViewCompat.@NonNull WebMessageListener listener) {
        WebkitUtils.onMainThreadSync(() -> WebViewCompat.addWebMessageListener(
                mWebView, jsObjectName, allowedOriginRules, listener));
    }

    public void removeWebMessageListener(final @NonNull String jsObjectName) {
        WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.removeWebMessageListener(mWebView, jsObjectName));
    }

    /**
     * @deprecated unreleased API to be removed
     */
    @Deprecated
    @SuppressWarnings("deprecation") // To be removed in 1.9.0
    public @NonNull ScriptHandler addDocumentStartJavaScript(
            @NonNull String script, @NonNull Set<String> allowedOriginRules) {
        return WebkitUtils.onMainThreadSync(() -> WebViewCompat.addDocumentStartJavaScript(
                mWebView, script, allowedOriginRules));
    }

    /**
     *
     */
    public void addWebMessageListener(
            @NonNull String jsObjectName,
            @NonNull Set<String> allowedOriginRules,
            @NonNull JavaScriptExecutionWorld world,
            final WebViewCompat.@NonNull WebMessageListener listener) {
        WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.addWebMessageListener(
                        mWebView, jsObjectName, allowedOriginRules, world, listener));
    }

    /**
     *
     */
    public void removeWebMessageListener(
            final @NonNull String jsObjectName, @NonNull JavaScriptExecutionWorld world) {
        WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.removeWebMessageListener(mWebView, world, jsObjectName));
    }

    /**
     *
     */
    public @NonNull ScriptHandler addJavaScriptOnEvent(
            @NonNull String script,
            int eventType,
            @NonNull Set<String> allowedOriginRules,
            @NonNull JavaScriptExecutionWorld world) {
        return WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.addJavaScriptOnEvent(
                        mWebView, script, eventType, allowedOriginRules, world));
    }

    /**
     *
     */
    public @NonNull JavaScriptExecutionWorld getExecutionWorld(@NonNull String worldName) {
        return WebkitUtils.onMainThreadSync(
                () -> WebViewCompat.getExecutionWorld(mWebView, worldName));
    }

    @SuppressLint("JavascriptInterface")
    public void addJavascriptInterface(final @NonNull Object object, final @NonNull String name) {
        WebkitUtils.onMainThreadSync(() -> mWebView.addJavascriptInterface(object, name));
    }

    /**
     * Calls loadUrl on the WebView and then waits onPageFinished
     * and onProgressChange to reach 100.
     * Test fails if the load timeout elapses.
     *
     * @param url The URL to load.
     */
    public void loadUrlAndWaitForCompletion(final @NonNull String url) {
        callAndWait(() -> mWebView.loadUrl(url));
    }

    /**
     * Calls {@link WebView#loadUrl(String, Map)} on the WebView and then waits for
     * {@code onPageFinished} and {@code onProgressChanged} to reach 100.
     * Test fails if the load timeout elapses.
     *
     * @param url                   The URL to load.
     * @param additionalHttpHeaders The additional HTTP headers to send with the URL load.
     */
    public void loadUrlAndWaitForCompletion(
            final @NonNull String url, final @NonNull Map<String, String> additionalHttpHeaders) {
        callAndWait(() -> mWebView.loadUrl(url, additionalHttpHeaders));
    }

    public void loadUrl(final @NonNull String url) {
        WebkitUtils.onMainThreadSync(() -> mWebView.loadUrl(url));
    }

    /**
     * Calls navigate on the WebView and then waits for onPageFinished
     * and onProgressChange to reach 100.
     * Test fails if the load timeout elapses.
     *
     * @param url The URL to load.
     */
    @WebViewCompat.ExperimentalNavigate
    public void navigateAndWaitForCompletion(final @NonNull String url,
            final @NonNull NavigationParameters navigationParameters) {
        callAndWait(() -> WebViewCompat.navigate(mWebView, url, navigationParameters));
    }

    /**
     * Calls {@link WebView#loadData} on the WebView and then waits onPageFinished
     * and onProgressChange to reach 100.
     * Test fails if the load timeout elapses.
     *
     * @param data     The data to load.
     * @param mimeType The mimeType to pass to loadData.
     * @param encoding The encoding to pass to loadData.
     */
    public void loadDataAndWaitForCompletion(final @NonNull String data,
            final @Nullable String mimeType, final @Nullable String encoding) {
        callAndWait(() -> mWebView.loadData(data, mimeType, encoding));
    }

    public void loadDataWithBaseURLAndWaitForCompletion(final @Nullable String baseUrl,
            final @NonNull String data, final @Nullable String mimeType,
            final @Nullable String encoding,
            final @Nullable String historyUrl) {
        callAndWait(() -> mWebView.loadDataWithBaseURL(
                baseUrl, data, mimeType, encoding, historyUrl));
    }

    /**
     * Use this only when JavaScript causes a page load to wait for the
     * page load to complete. Otherwise use loadUrlAndWaitForCompletion or
     * similar functions.
     */
    void waitForLoadCompletion() {
        waitForCriteria(LOAD_TIMEOUT, this::isLoaded);
        clearLoad();
    }

    private void waitForCriteria(long timeout, Callable<Boolean> doneCriteria) {
        if (isUiThread()) {
            waitOnUiThread(timeout, doneCriteria);
        } else {
            waitOnTestThread(timeout, doneCriteria);
        }
    }

    public @Nullable String getTitle() {
        return WebkitUtils.onMainThreadSync(() -> mWebView.getTitle());
    }

    public @NonNull WebSettings getSettings() {
        return WebkitUtils.onMainThreadSync(() -> mWebView.getSettings());
    }

    public @Nullable String getUrl() {
        return WebkitUtils.onMainThreadSync(() -> mWebView.getUrl());
    }

    public void postVisualStateCallbackCompat(final long requestId,
            final WebViewCompat.@NonNull VisualStateCallback callback) {
        WebkitUtils.onMainThreadSync(() -> WebViewCompat.postVisualStateCallback(
                mWebView, requestId, callback));
    }

    /**
     * Execute javascript synchronously, returning the result.
     */
    public @Nullable String evaluateJavascriptSync(final @NonNull String script) {
        return WebkitUtils.waitForFuture(WebkitUtils.callbackToFuture(
                receiver -> evaluateJavascript(script, receiver::onResult)));
    }

    public void evaluateJavascript(final @NonNull String script,
            final @Nullable ValueCallback<String> result) {
        WebkitUtils.onMainThread(() -> mWebView.evaluateJavascript(script, result));
    }

    public @NonNull WebViewClient getWebViewClient() {
        return getWebViewClient(mWebView);
    }

    public static @NonNull WebViewClient getWebViewClient(final @NonNull WebView webView) {
        return WebkitUtils.onMainThreadSync(() -> WebViewCompat.getWebViewClient(webView));
    }

    public @Nullable WebChromeClient getWebChromeClient() {
        return getWebChromeClient(mWebView);
    }

    public static @Nullable WebChromeClient getWebChromeClient(final @NonNull WebView webView) {
        return WebkitUtils.onMainThreadSync(() -> WebViewCompat.getWebChromeClient(webView));
    }

    public @NonNull WebView getWebViewOnCurrentThread() {
        return mWebView;
    }

    /**
     * Sets whether third party cookies are accepted for testing.
     */
    public void setAcceptThirdPartyCookies(final boolean accept) {
        WebkitUtils.onMainThreadSync(() ->
                CookieManager.getInstance().setAcceptThirdPartyCookies(
                        mWebView, accept));
    }

    /**
     * Wait for the current state of the DOM to be ready to render on the next draw.
     */
    public void waitForDOMReadyToRender() {
        ListenableFuture<Long> requestIdFuture = WebkitUtils.callbackToFuture(receiver -> {
            postVisualStateCallbackCompat(0, receiver::onResult);
        });
        try {
            WebkitUtils.waitForFuture(requestIdFuture);
        } catch (RuntimeException e) {
            if (e.getCause() instanceof TimeoutException) {
                throw new RuntimeException(
                        "Timeout while waiting for rendering. The most likely cause is that your "
                                + "device's display is off. Enable the 'stay awake while "
                                + "charging' developer option and try again.",
                        e);
            } else {
                throw e;
            }
        }
    }

    /**
     * Capture a bitmap representation of the current WebView state.
     *
     * This synchronises so that the bitmap contents reflects the current DOM state, rather than
     * potentially capturing a previously generated frame.
     */
    public @NonNull Bitmap captureBitmap() {
        WebSettingsCompat.setOffscreenPreRaster(getSettings(), true);
        waitForDOMReadyToRender();
        return WebkitUtils.onMainThreadSync(() -> {
            Bitmap bitmap = Bitmap.createBitmap(mWebView.getWidth(), mWebView.getHeight(),
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            mWebView.draw(canvas);
            return bitmap;
        });
    }

    /**
     * Returns true if the current thread is the UI thread based on the
     * Looper.
     */
    private static boolean isUiThread() {
        return (Looper.myLooper() == Looper.getMainLooper());
    }

    /**
     * @return Whether or not the load has finished.
     */
    // TODO(crbug.com/384100250): Refactor this class to not use synchronized methods
    @SuppressWarnings("BanSynchronizedMethods")
    private synchronized boolean isLoaded() {
        return mLoaded && mProgress == 100;
    }

    /**
     * Makes a WebView call, waits for completion and then resets the
     * load state in preparation for the next load call.
     *
     * @param call The call to make on the UI thread prior to waiting.
     */
    private void callAndWait(Runnable call) {
        assertFalse("WebViewOnUiThread.load*AndWaitForCompletion calls "
                + "may not be mixed with load* calls directly on WebView "
                + "without calling waitForLoadCompletion after the load", isLoaded());
        clearLoad(); // clear any extraneous signals from a previous load.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            call.run();
        } else {
            WebkitUtils.onMainThreadSync(call);
        }
        waitForLoadCompletion();
    }

    /**
     * Called whenever a load has been completed so that a subsequent call to
     * waitForLoadCompletion doesn't return immediately.
     */
    // TODO(crbug.com/384100250): Refactor this class to not use synchronized methods
    @SuppressWarnings("BanSynchronizedMethods")
    private synchronized void clearLoad() {
        mLoaded = false;
        mProgress = 0;
    }

    /**
     * Uses a polling mechanism, while pumping messages to check when the
     * criteria is met.
     */
    private void waitOnUiThread(long timeout, final Callable<Boolean> doneCriteria) {
        new PollingCheck(timeout) {
            @Override
            protected boolean check() {
                pumpMessages();
                try {
                    return doneCriteria.call();
                } catch (Exception e) {
                    fail("Unexpected error while checking the criteria: " + e.getMessage());
                    return true;
                }
            }
        }.run();
    }

    /**
     * Uses a wait/notify to check when the criteria is met.
     */
    // TODO(crbug.com/384100250): Refactor this class to not use synchronized methods
    @SuppressWarnings("BanSynchronizedMethods")
    private synchronized void waitOnTestThread(long timeout, Callable<Boolean> doneCriteria) {
        try {
            long waitEnd = SystemClock.uptimeMillis() + timeout;
            long timeRemaining = timeout;
            while (!doneCriteria.call() && timeRemaining > 0) {
                this.wait(timeRemaining);
                timeRemaining = waitEnd - SystemClock.uptimeMillis();
            }
            assertTrue("Action failed to complete before timeout", doneCriteria.call());
        } catch (InterruptedException e) {
            // We'll just drop out of the loop and fail
        } catch (Exception e) {
            fail("Unexpected error while checking the criteria: " + e.getMessage());
        }
    }

    /**
     * Pumps all currently-queued messages in the UI thread and then exits.
     * This is useful to force processing while running tests in the UI thread.
     */
    private void pumpMessages() {
        class ExitLoopException extends RuntimeException {
        }

        // Force loop to exit when processing this. Loop.quit() doesn't
        // work because this is the main Loop.
        WebkitUtils.onMainThread((Runnable) () -> {
            throw new ExitLoopException(); // exit loop!
        });
        try {
            // Pump messages until our message gets through.
            Looper.loop();
        } catch (ExitLoopException e) {
        }
    }

    /**
     * A WebChromeClient used to capture the onProgressChanged for use
     * in waitFor functions. If a test must override the WebChromeClient,
     * it can derive from this class or call onProgressChanged
     * directly.
     */
    public static class WaitForProgressClient extends WebChromeClientCompat {
        private final WebViewOnUiThread mOnUiThread;

        public WaitForProgressClient(@NonNull WebViewOnUiThread onUiThread) {
            mOnUiThread = onUiThread;
        }

        @Override
        @CallSuper
        public void onProgressChanged(WebView view, int newProgress) {
            super.onProgressChanged(view, newProgress);
            mOnUiThread.onProgressChanged(newProgress);
        }
    }

    /**
     * A WebViewClient that captures the onPageFinished for use in
     * waitFor functions. Using initializeWebView sets the WaitForLoadedClient
     * into the WebView. If a test needs to set a specific WebViewClient and
     * needs the waitForCompletion capability then it should derive from
     * WaitForLoadedClient or call WebViewOnUiThread.onPageFinished.
     */
    public static class WaitForLoadedClient extends WebViewClientCompat {
        private final WebViewOnUiThread mOnUiThread;

        public WaitForLoadedClient(@NonNull WebViewOnUiThread onUiThread) {
            mOnUiThread = onUiThread;
        }

        @Override
        @CallSuper
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            mOnUiThread.onPageFinished();
        }

        @Override
        @CallSuper
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            mOnUiThread.onPageStarted();
        }
    }
}
