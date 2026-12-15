/*
 * Copyright 2024 The Android Open Source Project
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

import static android.webkit.WebSettings.LOAD_DEFAULT;

import android.webkit.WebStorage;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.webkit.test.common.WebViewOnUiThread;
import androidx.webkit.test.common.WebkitUtils;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.QueueDispatcher;
import okhttp3.mockwebserver.RecordedRequest;

@RunWith(AndroidJUnit4.class)
public class WebStorageTest {
    WebViewOnUiThread mWebViewOnUiThread;

    @Before
    public void setUp() {
        mWebViewOnUiThread = new WebViewOnUiThread();
        mWebViewOnUiThread.getSettings().setCacheMode(LOAD_DEFAULT);
    }

    @After
    public void tearDown() {
        if (mWebViewOnUiThread != null) {
            mWebViewOnUiThread.cleanUp();
        }
    }

    @Test
    @MediumTest
    public void testDeleteBrowsingDataDeletesCache() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.DELETE_BROWSING_DATA);
        try (MockWebServer server = new MockWebServer()) {
            CountingQueueDispatcher dispatcher = new CountingQueueDispatcher();
            server.setDispatcher(dispatcher);
            server.start();

            MockResponse response = new MockResponse();
            response.setBody("response body");
            response.setHeader("Cache-Control", "max-age=604800");

            dispatcher.enqueueResponse(response);

            String url = server.url("/").toString();

            // Load twice, but we should only see one request.
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(url);
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(url);

            Assert.assertEquals(
                    "With cache headers, only one request should have made it to the server", 1,
                    dispatcher.getCountForPath("/"));

            CompletableFuture<Void> resultFuture = new CompletableFuture<>();
            WebkitUtils.onMainThread(
                    () -> WebStorageCompat.deleteBrowsingData(WebStorage.getInstance(),
                            () -> resultFuture.complete(null)));
            resultFuture.get(1, TimeUnit.SECONDS);

            dispatcher.enqueueResponse(response);
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(url);

            Assert.assertEquals("After deleting cache, a new request should be seen by the server",
                    2, dispatcher.getCountForPath("/"));
        }
    }

    @Test
    @MediumTest
    public void testDeleteBrowsingDataForSiteDeletesCache() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.DELETE_BROWSING_DATA);
        try (MockWebServer server = new MockWebServer();
                MockWebServer otherServer = new MockWebServer()) {
            CountingQueueDispatcher dispatcher = new CountingQueueDispatcher();
            server.setDispatcher(dispatcher);
            server.start();
            CountingQueueDispatcher otherDispatcher = new CountingQueueDispatcher();
            otherServer.setDispatcher(otherDispatcher);
            otherServer.start();

            MockResponse response = new MockResponse();
            response.setBody("response body");
            response.setHeader("Cache-Control", "max-age=604800");

            dispatcher.enqueueResponse(response);
            otherDispatcher.enqueueResponse(response);

            String url = server.url("/").toString();
            Assert.assertEquals("localhost", server.getHostName());
            String otherUrl = otherServer.url("/").toString().replace("localhost", "127.0.0.1");

            // First load the other site twice and check that it was only requested once.
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(otherUrl);
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(otherUrl);
            Assert.assertEquals(1, otherDispatcher.getCountForPath("/"));

            // Load twice, but we should only see one request.
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(url);
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(url);
            Assert.assertEquals(
                    "With cache headers, only one request should have made it to the server", 1,
                    dispatcher.getCountForPath("/"));

            CompletableFuture<Void> resultFuture = new CompletableFuture<>();
            WebkitUtils.onMainThreadSync(() -> {
                String actualSite = WebStorageCompat.deleteBrowsingDataForSite(
                        WebStorage.getInstance(), url, () -> resultFuture.complete(null));
                Assert.assertEquals("localhost", actualSite);
            });
            resultFuture.get(1, TimeUnit.SECONDS);

            dispatcher.enqueueResponse(response);
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(url);
            Assert.assertEquals("After deleting cache, a new request should be seen by the server",
                    2, dispatcher.getCountForPath("/"));

            mWebViewOnUiThread.loadUrlAndWaitForCompletion(otherUrl);
            Assert.assertEquals("The other site should still be in cache", 1,
                    otherDispatcher.getCountForPath("/"));

        }
    }

    @Test
    @MediumTest
    public void testDeleteBrowsingDataOptions() {
        DeleteBrowsingDataOptions defaults = new DeleteBrowsingDataOptions.Builder().build();
        Assert.assertTrue(defaults.getIncludedSites().isEmpty());
        Assert.assertTrue(defaults.getExcludedSites().isEmpty());
        Assert.assertEquals(DeleteBrowsingDataOptions.TIME_MIN_MILLIS,
                defaults.getStartTimeMillis());
        Assert.assertEquals(DeleteBrowsingDataOptions.TIME_MAX_MILLIS,
                defaults.getEndTimeMillis());

        Assert.assertThrows(IllegalArgumentException.class, () ->
                new DeleteBrowsingDataOptions.Builder().setIncludedSites(Collections.emptySet()));
        Assert.assertThrows(IllegalArgumentException.class, () ->
                new DeleteBrowsingDataOptions.Builder().setExcludedSites(Collections.emptySet()));
        Assert.assertThrows(IllegalStateException.class, () ->
                new DeleteBrowsingDataOptions.Builder()
                        .setIncludedSites(Collections.singleton("example.com"))
                        .setExcludedSites(Collections.singleton("example.org"))
                        .build());
        Assert.assertThrows(IllegalArgumentException.class, () ->
                new DeleteBrowsingDataOptions.Builder().setTimeRange(-1L, 100L));
        Assert.assertThrows(IllegalArgumentException.class, () ->
                new DeleteBrowsingDataOptions.Builder().setTimeRange(100L, 100L));
    }

    @Test
    @MediumTest
    public void testSelectiveBrowsingDataClearing() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.WEB_STORAGE_SELECTIVE_BROWSING_DATA_CLEARING);
        clearAllBrowsingData();
        try (MockWebServer server = new MockWebServer();
                MockWebServer otherServer = new MockWebServer()) {
            server.start();
            otherServer.start();

            MockResponse cookieResponse = new MockResponse()
                    .setBody("ok")
                    .addHeader("Set-Cookie", "k=v; Path=/");
            server.enqueue(cookieResponse);
            otherServer.enqueue(cookieResponse);

            mWebViewOnUiThread.loadUrlAndWaitForCompletion(server.url("/").toString());
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(
                    otherServer.url("/").toString().replace("localhost", "127.0.0.1"));

            Set<String> sitesBefore = getBrowsingDataSiteNames();
            Assert.assertTrue(sitesBefore.contains("localhost"));
            Assert.assertTrue(sitesBefore.contains("127.0.0.1"));

            deleteBrowsingData(new DeleteBrowsingDataOptions.Builder()
                    .setExcludedSites(Collections.singleton("127.0.0.1"))
                    .build());
            Set<String> sitesAfterExclude = getBrowsingDataSiteNames();
            Assert.assertFalse(sitesAfterExclude.contains("localhost"));
            Assert.assertTrue(sitesAfterExclude.contains("127.0.0.1"));

            deleteBrowsingData(new DeleteBrowsingDataOptions.Builder()
                    .setIncludedSites(Collections.singleton("127.0.0.1"))
                    .build());
            Assert.assertFalse(getBrowsingDataSiteNames().contains("127.0.0.1"));
        } finally {
            clearAllBrowsingData();
        }
    }

    @Test
    @MediumTest
    public void testDeleteBrowsingDataWithTimeRange() throws Exception {
        WebkitUtils.checkFeature(WebViewFeature.WEB_STORAGE_SELECTIVE_BROWSING_DATA_CLEARING);
        clearAllBrowsingData();
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            server.enqueue(new MockResponse()
                    .setBody("ok")
                    .addHeader("Set-Cookie", "k=v; Path=/"));

            long beforeLoadMillis = System.currentTimeMillis();
            mWebViewOnUiThread.loadUrlAndWaitForCompletion(server.url("/").toString());
            long afterLoadMillis = System.currentTimeMillis();

            Assert.assertTrue(getBrowsingDataSiteNames().contains("localhost"));

            // Time range strictly in the past should not delete the newly stored cookie.
            deleteBrowsingData(new DeleteBrowsingDataOptions.Builder()
                    .setTimeRange(DeleteBrowsingDataOptions.TIME_MIN_MILLIS,
                            Math.max(1L, beforeLoadMillis - 60_000L))
                    .build());
            Assert.assertTrue(getBrowsingDataSiteNames().contains("localhost"));

            // Time range strictly in the future should not delete the newly stored cookie.
            deleteBrowsingData(new DeleteBrowsingDataOptions.Builder()
                    .setTimeRange(afterLoadMillis + 60_000L,
                            DeleteBrowsingDataOptions.TIME_MAX_MILLIS)
                    .build());
            Assert.assertTrue(getBrowsingDataSiteNames().contains("localhost"));

            // Time range covering the cookie creation time should delete it.
            deleteBrowsingData(new DeleteBrowsingDataOptions.Builder()
                    .setTimeRange(Math.max(0L, beforeLoadMillis - 60_000L),
                            afterLoadMillis + 60_000L)
                    .build());
            Assert.assertFalse(getBrowsingDataSiteNames().contains("localhost"));
        } finally {
            clearAllBrowsingData();
        }
    }

    private void clearAllBrowsingData() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        WebkitUtils.onMainThreadSync(() -> WebStorageCompat.deleteBrowsingData(
                WebStorage.getInstance(), () -> future.complete(null)));
        WebkitUtils.waitForFuture(future);
    }

    private void deleteBrowsingData(DeleteBrowsingDataOptions options) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        WebkitUtils.onMainThreadSync(() -> WebStorageCompat.deleteBrowsingData(
                WebStorage.getInstance(), options, () -> future.complete(null)));
        WebkitUtils.waitForFuture(future);
    }

    private Set<String> getBrowsingDataSiteNames() {
        CompletableFuture<List<BrowsingDataSite>> future = new CompletableFuture<>();
        WebkitUtils.onMainThreadSync(() -> WebStorageCompat.getBrowsingDataSites(
                WebStorage.getInstance(), future::complete));
        Set<String> names = new HashSet<>();
        for (BrowsingDataSite site : WebkitUtils.waitForFuture(future)) {
            Assert.assertTrue(site.getStorageSizeBytes() >= 0);
            names.add(site.getSite());
        }
        return names;
    }

    /**
     * {@link MockWebServer} dispatcher that counts the number of sent responses.
     *
     * @noinspection NewClassNamingConvention
     */
    private static class CountingQueueDispatcher extends QueueDispatcher {

        private final Map<String, Integer> mCounts = new HashMap<>();

        @Override
        public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
            mCounts.compute(request.getPath(), (s, count) -> count == null ? 1 : count + 1);
            return super.dispatch(request);
        }

        int getCountForPath(String path) {
            //noinspection DataFlowIssue
            return mCounts.getOrDefault(path, 0);
        }
    }
}
