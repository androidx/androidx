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
import java.util.concurrent.LinkedBlockingQueue;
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

    private class MockWebChromeClient extends WebViewOnUiThread.WaitForProgressClient {
        private final BlockingQueue<Color> mThemeColors = new LinkedBlockingQueue<>();

        MockWebChromeClient() {
            super(mWebViewOnUiThread);
        }

        public Color waitForThemeColor() throws Exception {
            return WebkitUtils.waitForNextQueueElement(mThemeColors);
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
    }
}
