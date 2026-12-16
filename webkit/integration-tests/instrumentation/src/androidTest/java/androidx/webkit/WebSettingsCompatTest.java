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

package androidx.webkit;

import static androidx.webkit.WebViewMediaIntegrityApiStatusConfig.WEBVIEW_MEDIA_INTEGRITY_API_DISABLED;
import static androidx.webkit.WebViewMediaIntegrityApiStatusConfig.WEBVIEW_MEDIA_INTEGRITY_API_ENABLED;
import static androidx.webkit.WebViewMediaIntegrityApiStatusConfig.WEBVIEW_MEDIA_INTEGRITY_API_ENABLED_WITHOUT_APP_IDENTITY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.webkit.test.common.WebViewOnUiThread;
import androidx.webkit.test.common.WebkitUtils;

import org.jspecify.annotations.Nullable;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class WebSettingsCompatTest {
    WebViewOnUiThread mWebViewOnUiThread;

    @Before
    public void setUp() {
        mWebViewOnUiThread = new WebViewOnUiThread();
    }

    @After
    public void tearDown() {
        if (mWebViewOnUiThread != null) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.COOKIE_INTERCEPT)) {
                WebSettingsCompat.setCookiesIncludedInShouldInterceptRequest(
                        mWebViewOnUiThread.getSettings(), false);
            }
            mWebViewOnUiThread.cleanUp();
        }
        WebkitUtils.onMainThreadSync(() -> CookieManager.getInstance().removeAllCookies(value -> {
        }));
    }

    private class FaviconChromeClient extends WebChromeClient {
        private final BlockingQueue<Bitmap> mReceivedIcons = new LinkedBlockingQueue<>();
        private static final long FAVICON_TIMEOUT = 500;

        @Nullable
        public Bitmap waitForNextIcon() throws InterruptedException {
            return mReceivedIcons.poll(FAVICON_TIMEOUT, TimeUnit.MILLISECONDS);
        }

        @Override
        public void onReceivedIcon(WebView view, Bitmap icon) {
            Assert.assertNotNull(icon);
            mReceivedIcons.add(icon);
            super.onReceivedIcon(view, icon);
        }
    }

    /**
     * This should remain functionally equivalent to
     * android.webkit.cts.WebSettingsTest#testOffscreenPreRaster. Modifications to this test should
     * be reflected in that test as necessary. See http://go/modifying-webview-cts.
     */
    @Test
    public void testOffscreenPreRaster() {
        WebkitUtils.checkFeature(WebViewFeature.OFF_SCREEN_PRERASTER);

        assertFalse(WebSettingsCompat.getOffscreenPreRaster(mWebViewOnUiThread.getSettings()));

        WebSettingsCompat.setOffscreenPreRaster(mWebViewOnUiThread.getSettings(), true);
        assertTrue(WebSettingsCompat.getOffscreenPreRaster(mWebViewOnUiThread.getSettings()));
    }

    /**
     * This should remain functionally equivalent to
     * android.webkit.cts.WebSettingsTest#testEnableSafeBrowsing. Modifications to this test should
     * be reflected in that test as necessary. See http://go/modifying-webview-cts.
     */
    @Test
    public void testEnableSafeBrowsing() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.SAFE_BROWSING_ENABLE);

        WebSettingsCompat.setSafeBrowsingEnabled(mWebViewOnUiThread.getSettings(), false);
        assertFalse(WebSettingsCompat.getSafeBrowsingEnabled(mWebViewOnUiThread.getSettings()));
    }

    /**
     * This should remain functionally equivalent to
     * android.webkit.cts.WebSettingsTest#testDisabledActionModeMenuItems. Modifications to this
     * test should be reflected in that test as necessary. See http://go/modifying-webview-cts.
     */
    @Test
    public void testDisabledActionModeMenuItems() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.DISABLED_ACTION_MODE_MENU_ITEMS);

        assertEquals("Disabled action mode items should default to MENU_ITEM_NONE",
                WebSettings.MENU_ITEM_NONE,
                WebSettingsCompat.getDisabledActionModeMenuItems(mWebViewOnUiThread.getSettings()));

        WebSettingsCompat.setDisabledActionModeMenuItems(mWebViewOnUiThread.getSettings(),
                WebSettings.MENU_ITEM_SHARE);
        assertEquals("Disabled action mode items should have been set to MENU_ITEM_SHARE",
                WebSettings.MENU_ITEM_SHARE,
                WebSettingsCompat.getDisabledActionModeMenuItems(mWebViewOnUiThread.getSettings()));

        WebSettingsCompat.setDisabledActionModeMenuItems(mWebViewOnUiThread.getSettings(),
                WebSettings.MENU_ITEM_PROCESS_TEXT | WebSettings.MENU_ITEM_WEB_SEARCH);
        assertEquals("Disabled action mode items should have been set to (MENU_ITEM_PROCESS_TEXT "
                        + "| MENU_ITEM_WEB_SEARCH)",
                WebSettings.MENU_ITEM_PROCESS_TEXT | WebSettings.MENU_ITEM_WEB_SEARCH,
                WebSettingsCompat.getDisabledActionModeMenuItems(mWebViewOnUiThread.getSettings()));
    }

    @Test
    public void testEnterpriseAuthenticationAppLinkPolicyEnabled() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.ENTERPRISE_AUTHENTICATION_APP_LINK_POLICY);

        assertTrue(WebSettingsCompat.getEnterpriseAuthenticationAppLinkPolicyEnabled(
                mWebViewOnUiThread.getSettings()));

        WebSettingsCompat.setEnterpriseAuthenticationAppLinkPolicyEnabled(
                mWebViewOnUiThread.getSettings(), false);
        assertFalse(WebSettingsCompat.getEnterpriseAuthenticationAppLinkPolicyEnabled(
                mWebViewOnUiThread.getSettings()));

        WebSettingsCompat.setEnterpriseAuthenticationAppLinkPolicyEnabled(
                mWebViewOnUiThread.getSettings(), true);
        assertTrue(WebSettingsCompat.getEnterpriseAuthenticationAppLinkPolicyEnabled(
                mWebViewOnUiThread.getSettings()));
    }

    @SuppressWarnings("deprecation")
    @Test
    public void testAttributionRegistrationBehaviorChange() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR);
        WebSettings settings = mWebViewOnUiThread.getSettings();

        Assert.assertEquals("App Source and Web Trigger is the expected default",
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_WEB_TRIGGER,
                WebSettingsCompat.getAttributionRegistrationBehavior(settings));

        WebSettingsCompat.setAttributionRegistrationBehavior(settings,
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED);
        Assert.assertEquals(WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED,
                WebSettingsCompat.getAttributionRegistrationBehavior(settings));

        WebSettingsCompat.setAttributionRegistrationBehavior(settings,
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_WEB_TRIGGER);
        Assert.assertEquals(WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_WEB_TRIGGER,
                WebSettingsCompat.getAttributionRegistrationBehavior(settings));

        WebSettingsCompat.setAttributionRegistrationBehavior(settings,
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_WEB_SOURCE_AND_WEB_TRIGGER);
        Assert.assertEquals(WebSettingsCompat.ATTRIBUTION_BEHAVIOR_WEB_SOURCE_AND_WEB_TRIGGER,
                WebSettingsCompat.getAttributionRegistrationBehavior(settings));

        WebSettingsCompat.setAttributionRegistrationBehavior(settings,
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_APP_TRIGGER);
        Assert.assertEquals(WebSettingsCompat.ATTRIBUTION_BEHAVIOR_APP_SOURCE_AND_APP_TRIGGER,
                WebSettingsCompat.getAttributionRegistrationBehavior(settings));

    }

    @Test
    public void testWebViewMediaIntegrityApiDefaultStatus() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        Assert.assertEquals(WEBVIEW_MEDIA_INTEGRITY_API_ENABLED,
                WebSettingsCompat.getWebViewMediaIntegrityApiStatus(settings).getDefaultStatus());
        Assert.assertTrue(WebSettingsCompat.getWebViewMediaIntegrityApiStatus(
                settings).getOverrideRules().isEmpty());
    }

    @Test
    public void testSetWebViewMediaIntegrityApiWithNoRules() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS);
        WebSettings settings = mWebViewOnUiThread.getSettings();

        WebViewMediaIntegrityApiStatusConfig config =
                new WebViewMediaIntegrityApiStatusConfig.Builder(
                        WEBVIEW_MEDIA_INTEGRITY_API_DISABLED).build();
        WebSettingsCompat.setWebViewMediaIntegrityApiStatus(settings, config);
        Assert.assertEquals(WEBVIEW_MEDIA_INTEGRITY_API_DISABLED,
                WebSettingsCompat.getWebViewMediaIntegrityApiStatus(settings).getDefaultStatus());
        Assert.assertTrue(WebSettingsCompat.getWebViewMediaIntegrityApiStatus(
                settings).getOverrideRules().isEmpty());
    }

    @Test
    public void testSetWebViewMediaIntegrityApiWithRules() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS);
        WebSettings settings = mWebViewOnUiThread.getSettings();

        WebViewMediaIntegrityApiStatusConfig config =
                new WebViewMediaIntegrityApiStatusConfig.Builder(
                        WEBVIEW_MEDIA_INTEGRITY_API_ENABLED_WITHOUT_APP_IDENTITY).addOverrideRule(
                        "http://*.example.com", WEBVIEW_MEDIA_INTEGRITY_API_ENABLED).build();
        WebSettingsCompat.setWebViewMediaIntegrityApiStatus(settings, config);
        Assert.assertEquals(WEBVIEW_MEDIA_INTEGRITY_API_ENABLED_WITHOUT_APP_IDENTITY,
                WebSettingsCompat.getWebViewMediaIntegrityApiStatus(settings).getDefaultStatus());
        Assert.assertEquals(1, WebSettingsCompat.getWebViewMediaIntegrityApiStatus(
                settings).getOverrideRules().size());
    }

    @Test
    public void testSetWebViewMediaIntegrityApiWithInvalidStatus() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        int invalidStatus = 15;

        WebViewMediaIntegrityApiStatusConfig config =
                new WebViewMediaIntegrityApiStatusConfig.Builder(invalidStatus).build();
        Assert.assertThrows(IllegalArgumentException.class,
                () -> WebSettingsCompat.setWebViewMediaIntegrityApiStatus(settings, config));
        Assert.assertTrue(WebSettingsCompat.getWebViewMediaIntegrityApiStatus(
                settings).getOverrideRules().isEmpty());
    }

    @Test
    public void testSetWebViewMediaIntegrityApiWithInvalidRules() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        String validRule = "http://*.example.com";
        String invalidRule1 = "http://xyz.*.com";
        String invalidRule2 = "customscheme://xyz";

        WebViewMediaIntegrityApiStatusConfig config =
                new WebViewMediaIntegrityApiStatusConfig.Builder(
                        WEBVIEW_MEDIA_INTEGRITY_API_DISABLED).addOverrideRule(validRule,
                        WEBVIEW_MEDIA_INTEGRITY_API_ENABLED).addOverrideRule(invalidRule1,
                        WEBVIEW_MEDIA_INTEGRITY_API_ENABLED).addOverrideRule(invalidRule2,
                        WEBVIEW_MEDIA_INTEGRITY_API_ENABLED).build();
        Exception error = Assert.assertThrows(IllegalArgumentException.class,
                () -> WebSettingsCompat.setWebViewMediaIntegrityApiStatus(settings, config));
        Assert.assertTrue(error.getMessage().contains(invalidRule1));
        Assert.assertTrue(error.getMessage().contains(invalidRule2));
        Assert.assertTrue(WebSettingsCompat.getWebViewMediaIntegrityApiStatus(
                settings).getOverrideRules().isEmpty());
    }

    @Test
    public void testWebauthnSupport() throws Throwable {
        WebkitUtils.checkFeature(WebViewFeature.WEB_AUTHENTICATION);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        mWebViewOnUiThread.setCleanupTask(() -> WebkitUtils.onMainThreadSync(
                () -> WebSettingsCompat.setWebAuthenticationSupport(settings,
                        WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_NONE)));

        WebkitUtils.onMainThreadSync(() -> {
            Assert.assertEquals("NONE is the expected default",
                    WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_NONE,
                    WebSettingsCompat.getWebAuthenticationSupport(settings));

            WebSettingsCompat.setWebAuthenticationSupport(settings,
                    WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP);
            Assert.assertEquals(WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP,
                    WebSettingsCompat.getWebAuthenticationSupport(settings));

            WebSettingsCompat.setWebAuthenticationSupport(settings,
                    WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER);
            Assert.assertEquals(WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER,
                    WebSettingsCompat.getWebAuthenticationSupport(settings));
        });
    }

    @Test
    public void testSpeculativeLoading() {
        WebkitUtils.checkFeature(WebViewFeature.SPECULATIVE_LOADING);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        mWebViewOnUiThread.setCleanupTask(
                () -> WebSettingsCompat.setSpeculativeLoadingStatus(settings,
                        WebSettingsCompat.SPECULATIVE_LOADING_DISABLED));

        Assert.assertEquals("DISABLED should be the default",
                WebSettingsCompat.SPECULATIVE_LOADING_DISABLED,
                WebSettingsCompat.getSpeculativeLoadingStatus(settings));

        WebSettingsCompat.setSpeculativeLoadingStatus(settings,
                WebSettingsCompat.SPECULATIVE_LOADING_PRERENDER_ENABLED);
        Assert.assertEquals(WebSettingsCompat.SPECULATIVE_LOADING_PRERENDER_ENABLED,
                WebSettingsCompat.getSpeculativeLoadingStatus(settings));

    }

    @Test
    public void testBFCache() {
        WebkitUtils.checkFeature(WebViewFeature.BACK_FORWARD_CACHE);
        WebSettings settings = mWebViewOnUiThread.getSettings();

        assertFalse("disabled should be the default",
                WebSettingsCompat.getBackForwardCacheEnabled(settings));

        WebSettingsCompat.setBackForwardCacheEnabled(settings, true);
        Assert.assertTrue(WebSettingsCompat.getBackForwardCacheEnabled(settings));
    }

    @SuppressWarnings({"deprecation", "removal"})
    @Test
    public void testBFCacheSettings() {
        WebkitUtils.checkFeature(WebViewFeature.BACK_FORWARD_CACHE_SETTINGS_EXPERIMENTAL_V3);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        final int pageLimit = 5;
        final int timeout = 96000;

        BackForwardCacheSettings backForwardCacheSettings =
                WebSettingsCompat.getBackForwardCacheSettings(settings);
        backForwardCacheSettings.setMaxPagesInCache(pageLimit);
        backForwardCacheSettings.setTimeoutSeconds(timeout);

        BackForwardCacheSettings newBackForwardCacheSettings =
                WebSettingsCompat.getBackForwardCacheSettings(settings);
        Assert.assertEquals(backForwardCacheSettings.getMaxPagesInCache(),
                newBackForwardCacheSettings.getMaxPagesInCache());
        Assert.assertEquals(backForwardCacheSettings.getTimeoutSeconds(),
                newBackForwardCacheSettings.getTimeoutSeconds());
    }

    @Test
    public void testPaymentRequestSupport() {
        WebkitUtils.checkFeature(WebViewFeature.PAYMENT_REQUEST);
        WebSettings settings = mWebViewOnUiThread.getSettings();

        assertFalse("PaymentRequest API should be disabled by default.",
                WebSettingsCompat.getPaymentRequestEnabled(settings));

        WebSettingsCompat.setPaymentRequestEnabled(settings, true);
        assertTrue(WebSettingsCompat.getPaymentRequestEnabled(settings));

        // Reset to the default state to avoid leaking state to the other test cases.
        WebSettingsCompat.setPaymentRequestEnabled(settings, false);
    }

    @Test
    public void testPaymentRequestHasEnrolledInstrumentSupport() {
        WebkitUtils.checkFeature(WebViewFeature.PAYMENT_REQUEST);
        WebSettings settings = mWebViewOnUiThread.getSettings();

        assertTrue("PaymentRequest.hasEnrolledInstrument() should be enabled by default.",
                WebSettingsCompat.getHasEnrolledInstrumentEnabled(settings));

        WebSettingsCompat.setHasEnrolledInstrumentEnabled(settings, false);
        assertFalse(WebSettingsCompat.getHasEnrolledInstrumentEnabled(settings));

        // Reset to the default state to avoid leaking state to the other test cases.
        WebSettingsCompat.setHasEnrolledInstrumentEnabled(settings, true);
    }

    @Test
    public void testCookieInterceptReceivesHeaderAndSetsCookies() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.COOKIE_INTERCEPT);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        WebSettingsCompat.setCookiesIncludedInShouldInterceptRequest(settings, true);
        settings.setJavaScriptEnabled(true);

        String interceptUrl = "http://example.com/intercept.html";

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setCookie(interceptUrl, "foo=bar");

        BlockingQueue<Map<String, String>> interceptInfo = new LinkedBlockingQueue<>();
        setCookieInterceptWebViewClient(interceptUrl, interceptInfo);
        mWebViewOnUiThread.loadUrlAndWaitForCompletion(interceptUrl);

        Map<String, String> requestHeaders = interceptInfo.take();
        Assert.assertTrue(requestHeaders.containsKey("Cookie"));
        Assert.assertEquals("foo=bar", requestHeaders.get("Cookie"));

        Set<String> cookies = new HashSet<>(
                CookieManagerCompat.getCookieInfo(cookieManager, interceptUrl));
        Assert.assertEquals(
                Set.of("foo=bar; domain=example.com; path=/",
                        "bar=baz; domain=example.com; path=/",
                        "baz=foo; domain=example.com; path=/"), cookies);
    }

    @Test
    public void testCookieInterceptNoHeadersAndSetsNoCookiesIfDisabled() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.COOKIE_INTERCEPT);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        WebSettingsCompat.setCookiesIncludedInShouldInterceptRequest(settings, false);
        settings.setJavaScriptEnabled(true);

        String interceptUrl = "http://example.com/intercept.html";

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setCookie(interceptUrl, "foo=bar");

        BlockingQueue<Map<String, String>> interceptInfo = new LinkedBlockingQueue<>();
        setCookieInterceptWebViewClient(interceptUrl, interceptInfo);
        mWebViewOnUiThread.loadUrl(interceptUrl);
        Map<String, String> requestHeaders = interceptInfo.take();
        // No cookie header in the request.
        Assert.assertFalse(requestHeaders.containsKey("Cookie"));

        // No updates made to stored cookies.
        Set<String> cookies = new HashSet<>(
                CookieManagerCompat.getCookieInfo(cookieManager, interceptUrl));
        Assert.assertEquals(Set.of("foo=bar; domain=example.com; path=/"), cookies);
    }

    @Test
    public void testSetDownloadFaviconsEnabledFalse() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.DOWNLOAD_FAVICONS_ENABLED);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        WebSettingsCompat.setDownloadFaviconsEnabled(settings, false);
        Assert.assertFalse(WebSettingsCompat.getDownloadFaviconsEnabled(settings));

        FaviconChromeClient iconClient = new FaviconChromeClient();
        mWebViewOnUiThread.setWebChromeClient(iconClient);
        mWebViewOnUiThread.loadUrl("https://www.google.com");
        Assert.assertNull(iconClient.waitForNextIcon());
    }

    @Test
    public void testWebSearchHandledByApp() {
        WebkitUtils.checkFeature(WebViewFeature.WEB_SEARCH_HANDLED_BY_APP);
        WebSettings settings = mWebViewOnUiThread.getSettings();
        Assert.assertFalse(WebSettingsCompat.isWebSearchHandledByApp(settings));

        WebSettingsCompat.setWebSearchHandledByApp(settings, true);
        Assert.assertTrue(WebSettingsCompat.isWebSearchHandledByApp(settings));

        WebSettingsCompat.setWebSearchHandledByApp(settings, false);
        Assert.assertFalse(WebSettingsCompat.isWebSearchHandledByApp(settings));
    }

    private void setCookieInterceptWebViewClient(String interceptUrl,
            BlockingQueue<Map<String, String>> interceptInfo) {
        mWebViewOnUiThread.setWebViewClient(
                new WebViewOnUiThread.WaitForLoadedClient(mWebViewOnUiThread) {
                    @Override
                    public @Nullable WebResourceResponse shouldInterceptRequest(WebView view,
                            WebResourceRequest request) {
                        String requestUrl = request.getUrl().toString();
                        if (requestUrl.equals(interceptUrl)) {
                            interceptInfo.add(request.getRequestHeaders());
                            WebResourceResponseCompat response = new WebResourceResponseCompat(
                                    "text/html", "utf-8",
                                    new ByteArrayInputStream(
                                            "hello, world".getBytes(StandardCharsets.UTF_8)));
                            response.setCookies(List.of("bar=baz", "baz=foo"));
                            return response.toWebResourceResponse();
                        }
                        return null;
                    }
                });
    }

}
