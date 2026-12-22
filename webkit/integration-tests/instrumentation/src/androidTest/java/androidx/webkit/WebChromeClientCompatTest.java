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

package androidx.webkit;

import android.graphics.Color;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.filters.SdkSuppress;
import androidx.webkit.test.common.WebViewOnUiThread;
import androidx.webkit.test.common.WebkitUtils;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@MediumTest
@RunWith(AndroidJUnit4.class)
public class WebChromeClientCompatTest {
    private WebViewOnUiThread mWebViewOnUiThread;

    // The theme-color callbacks only trigger on the WebView if it is the
    // primary document, which requires the WebView to be displayed in an
    // active Activity
    @Rule
    public final ActivityScenarioRule<WebViewTestActivity> mActivityScenarioRule =
            new ActivityScenarioRule<>(WebViewTestActivity.class);

    @Before
    public void setUp() {
        AtomicReference<WebViewTestActivity> outerActivity = new AtomicReference<>();
        mActivityScenarioRule.getScenario().onActivity(outerActivity::set);

        WebViewTestActivity activity = outerActivity.get();
        mWebViewOnUiThread = new WebViewOnUiThread(activity.getWebView());
        mWebViewOnUiThread.getSettings().setJavaScriptEnabled(true);
    }

    @After
    public void tearDown() {
        if (mWebViewOnUiThread != null) {
            mWebViewOnUiThread.cleanUp();
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    public void testOnReceivedThemeColor() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.THEME_COLOR_CALLBACK);

        final MockWebChromeClient webChromeClient = new MockWebChromeClient();
        mWebViewOnUiThread.setWebChromeClient(webChromeClient);

        String data = "<html><meta name=\"theme-color\" content=\"red\"></html>";
        mWebViewOnUiThread.loadDataAndWaitForCompletion(data, "text/html", null);

        Color themeColor = webChromeClient.waitForThemeColor();
        Assert.assertEquals(Color.RED, themeColor.toArgb());

        mWebViewOnUiThread.evaluateJavascriptSync(
                "document.querySelector('meta').setAttribute('content', '#0000ff');");

        themeColor = webChromeClient.waitForThemeColor();
        Assert.assertEquals(Color.BLUE, themeColor.toArgb());
    }

    @Test
    public void testOnRequestScreenOrientationLockAndUnlock() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.SCREEN_ORIENTATION_LOCK);

        final MockWebChromeClient webChromeClient = new MockWebChromeClient();
        webChromeClient.setAcceptOrientationLock(true);
        mWebViewOnUiThread.setWebChromeClient(webChromeClient);

        String html =
                "<html><body style='margin:0;width:100vw;height:100vh;' "
                        + "onclick='document.documentElement.requestFullscreen()'></body></html>";
        mWebViewOnUiThread.loadDataAndWaitForCompletion(html, "text/html", null);

        // Tap the WebView to provide user activation for entering fullscreen.
        tapWebViewCenter();
        webChromeClient.waitForCustomViewShown();

        mWebViewOnUiThread.evaluateJavascriptSync(
                "screen.orientation.lock('landscape-primary').catch(() => {});");
        Assert.assertEquals(
                Integer.valueOf(WebChromeClientCompat.SCREEN_ORIENTATION_LOCK_LANDSCAPE_PRIMARY),
                webChromeClient.waitForOrientationLock());

        mWebViewOnUiThread.evaluateJavascriptSync("screen.orientation.unlock();");
        webChromeClient.waitForOrientationUnlock();
    }

    @Test
    public void testOnRequestScreenOrientationLockDeclined() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.SCREEN_ORIENTATION_LOCK);

        final MockWebChromeClient webChromeClient = new MockWebChromeClient();
        webChromeClient.setAcceptOrientationLock(false);
        mWebViewOnUiThread.setWebChromeClient(webChromeClient);

        final BlockingQueue<String> lockResults = new LinkedBlockingQueue<>();
        mWebViewOnUiThread.addJavascriptInterface(
                new Object() {
                    @JavascriptInterface
                    public void onResult(String result) {
                        lockResults.add(result);
                    }
                },
                "lockResult");

        String html =
                "<html><body style='margin:0;width:100vw;height:100vh;' "
                        + "onclick='document.documentElement.requestFullscreen()'></body></html>";
        mWebViewOnUiThread.loadDataAndWaitForCompletion(html, "text/html", null);

        tapWebViewCenter();
        webChromeClient.waitForCustomViewShown();

        mWebViewOnUiThread.evaluateJavascriptSync(
                "screen.orientation.lock('portrait-primary')"
                        + ".then(() => lockResult.onResult('resolved'))"
                        + ".catch(e => lockResult.onResult(e.name));");
        Assert.assertEquals(
                Integer.valueOf(WebChromeClientCompat.SCREEN_ORIENTATION_LOCK_PORTRAIT_PRIMARY),
                webChromeClient.waitForOrientationLock());
        Assert.assertEquals(
                "NotSupportedError", WebkitUtils.waitForNextQueueElement(lockResults));
    }

    private void tapWebViewCenter() {
        WebkitUtils.onMainThreadSync(() -> {
            WebView webView = mWebViewOnUiThread.getWebViewOnCurrentThread();
            float x = webView.getWidth() / 2f;
            float y = webView.getHeight() / 2f;
            long downTime = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN,
                    x, y, 0);
            MotionEvent up = MotionEvent.obtain(downTime, downTime + 10, MotionEvent.ACTION_UP,
                    x, y, 0);
            webView.dispatchTouchEvent(down);
            webView.dispatchTouchEvent(up);
            down.recycle();
            up.recycle();
        });
    }

    private class MockWebChromeClient extends WebViewOnUiThread.WaitForProgressClient {
        private final BlockingQueue<Color> mThemeColors = new LinkedBlockingQueue<>();
        private final BlockingQueue<Integer> mOrientationLocks = new LinkedBlockingQueue<>();
        private final CountDownLatch mCustomViewShownLatch = new CountDownLatch(1);
        private final CountDownLatch mOrientationUnlockLatch = new CountDownLatch(1);
        private final AtomicBoolean mAcceptOrientationLock = new AtomicBoolean(false);

        MockWebChromeClient() {
            super(mWebViewOnUiThread);
        }

        public void setAcceptOrientationLock(boolean accept) {
            mAcceptOrientationLock.set(accept);
        }

        public Color waitForThemeColor() throws Exception {
            return WebkitUtils.waitForNextQueueElement(mThemeColors);
        }

        public void waitForCustomViewShown() throws InterruptedException {
            Assert.assertTrue(
                    "Timed out waiting for onShowCustomView",
                    mCustomViewShownLatch.await(
                            WebkitUtils.TEST_TIMEOUT_MS, TimeUnit.MILLISECONDS));
        }

        public Integer waitForOrientationLock() throws Exception {
            return WebkitUtils.waitForNextQueueElement(mOrientationLocks);
        }

        public void waitForOrientationUnlock() throws InterruptedException {
            Assert.assertTrue(
                    "Timed out waiting for onRequestScreenOrientationUnlock",
                    mOrientationUnlockLatch.await(
                            WebkitUtils.TEST_TIMEOUT_MS, TimeUnit.MILLISECONDS));
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            mCustomViewShownLatch.countDown();
        }

        @Override
        public void onHideCustomView() {
            // Required alongside onShowCustomView for WebView fullscreen support.
        }

        @Override
        public void onReceivedThemeColor(WebView view, Color color) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                throw new IllegalStateException(
                        "onReceivedThemeColor was not called on the UI thread.");
            }

            super.onReceivedThemeColor(view, color);
            mThemeColors.add(color);
        }

        @Override
        public boolean onRequestScreenOrientationLock(WebView view, int requestedOrientation) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                throw new IllegalStateException(
                        "onRequestScreenOrientationLock was not called on the UI thread.");
            }

            mOrientationLocks.add(requestedOrientation);
            return mAcceptOrientationLock.get();
        }

        @Override
        public void onRequestScreenOrientationUnlock(WebView view) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                throw new IllegalStateException(
                        "onRequestScreenOrientationUnlock was not called on the UI thread.");
            }

            super.onRequestScreenOrientationUnlock(view);
            mOrientationUnlockLatch.countDown();
        }
    }
}
