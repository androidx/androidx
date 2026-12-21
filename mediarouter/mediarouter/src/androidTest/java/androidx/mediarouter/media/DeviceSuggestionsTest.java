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

package androidx.mediarouter.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.os.Build;

import androidx.mediarouter.testing.MediaRouterTestHelper;
import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.concurrent.DirectExecutor;

import org.jspecify.annotations.NonNull;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
public class DeviceSuggestionsTest {

    private static final int TIMEOUT_SECONDS = 10;
    private static final String ROUTE_ID = "test_route_id";
    private static final String ROUTE_NAME = "Test Route";
    private static final MediaRouteSelector SELECTOR =
            new MediaRouteSelector.Builder().addControlCategory("placeholder category").build();

    private Context mContext;
    private MediaRouter mMediaRouterUnderTest;
    private MediaRouter.RouteInfo mMr2Route;

    private final MediaRouter.Callback mCallback = new MediaRouter.Callback() {};

    private final MediaRouter.DeviceSuggestionsUpdatesCallback mDeviceSuggestionsUpdatesCallback =
            new MediaRouter.DeviceSuggestionsUpdatesCallback() {
                @Override
                public void onSuggestionsUpdated(
                        @NonNull String suggestingPackageName,
                        @NonNull List<SuggestedDeviceInfo> suggestedDeviceInfo) {}

                @Override
                public void onSuggestionsCleared(@NonNull String suggestingPackageName) {}

                @Override
                public void onSuggestionsRequested() {}
            };

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        MediaRouter2TestActivity.startActivity(mContext);

        runOnMain(
                () -> {
                    mMediaRouterUnderTest = MediaRouter.getInstance(mContext);
                    // Any registered callback makes MediaRoute2Provider register MediaRouter2 with
                    // the system, which is required for setDeviceSuggestions().
                    mMediaRouterUnderTest.addCallback(
                            SELECTOR, mCallback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
                    mMr2Route = createMr2BackedRoute();
                });
    }

    @After
    public void tearDown() {
        runOnMain(
                () -> {
                    mMediaRouterUnderTest.clearDeviceSuggestions();
                    mMediaRouterUnderTest.removeCallback(mCallback);
                    MediaRouterTestHelper.resetMediaRouter();
                });
        MediaRouter2TestActivity.finishActivity();
    }

    @Test
    @SmallTest
    @UiThreadTest
    public void getDeviceSuggestions_withoutSettingDeviceSuggestions_returnsEmptyMap() {
        Map<String, List<SuggestedDeviceInfo>> deviceSuggestionsMap =
                mMediaRouterUnderTest.getDeviceSuggestions();

        assertTrue(deviceSuggestionsMap.isEmpty());
    }

    @Test
    @UiThreadTest
    public void getDeviceSuggestions_afterSettingDeviceSuggestions_returnsDeviceSuggestions() {
        mMediaRouterUnderTest.setDeviceSuggestions(List.of(mMr2Route));

        Map<String, List<SuggestedDeviceInfo>> deviceSuggestionsMap =
                mMediaRouterUnderTest.getDeviceSuggestions();
        assertTrue(deviceSuggestionsMap.containsKey(mContext.getPackageName()));
        List<SuggestedDeviceInfo> suggestedDevices =
                deviceSuggestionsMap.get(mContext.getPackageName());
        assertNotNull(suggestedDevices);
        assertEquals(1, suggestedDevices.size());
        SuggestedDeviceInfo suggestedDeviceFetched = suggestedDevices.get(0);
        assertEquals(mMr2Route.getName(), suggestedDeviceFetched.getDeviceDisplayName());
        assertEquals(mMr2Route.getId(), suggestedDeviceFetched.getRouteId());
        assertEquals(mMr2Route.getDeviceType(), suggestedDeviceFetched.getType());
    }

    @Test
    @UiThreadTest
    public void getDeviceSuggestions_afterClearingDeviceSuggestions_returnsEmptyMap() {
        mMediaRouterUnderTest.setDeviceSuggestions(List.of(mMr2Route));

        mMediaRouterUnderTest.clearDeviceSuggestions();

        Map<String, List<SuggestedDeviceInfo>> deviceSuggestionsMap =
                mMediaRouterUnderTest.getDeviceSuggestions();
        assertTrue(deviceSuggestionsMap.isEmpty());
    }

    @Test
    @UiThreadTest
    public void setDeviceSuggestions_withSystemRoute_filtersOutSystemRoute() {
        MediaRouter.RouteInfo defaultRoute = mMediaRouterUnderTest.getDefaultRoute();
        assertTrue(defaultRoute.isSystemRoute());

        mMediaRouterUnderTest.setDeviceSuggestions(List.of(defaultRoute));

        Map<String, List<SuggestedDeviceInfo>> deviceSuggestionsMap =
                mMediaRouterUnderTest.getDeviceSuggestions();
        assertTrue(deviceSuggestionsMap.containsKey(mContext.getPackageName()));
        List<SuggestedDeviceInfo> suggestedDevices =
                deviceSuggestionsMap.get(mContext.getPackageName());
        assertNotNull(suggestedDevices);
        assertTrue(suggestedDevices.isEmpty());
    }

    @Test
    @UiThreadTest
    public void
            unregisterDeviceSuggestionsUpdatesCallback_withoutCallbackRegistered_doesNotCrash() {
        mMediaRouterUnderTest.unregisterDeviceSuggestionsUpdatesCallback(
                mDeviceSuggestionsUpdatesCallback);
    }

    @Test
    public void registerDeviceSuggestionsUpdatesCallback_getsCalledWhenDeviceSuggestionsAreSet()
            throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        final SuggestedDeviceInfo[] receivedSuggestion = new SuggestedDeviceInfo[1];
        MediaRouter.DeviceSuggestionsUpdatesCallback callback =
                new MediaRouter.DeviceSuggestionsUpdatesCallback() {
                    @Override
                    public void onSuggestionsUpdated(
                            @NonNull String suggestingPackageName,
                            @NonNull List<SuggestedDeviceInfo> suggestedDeviceInfo) {
                        receivedSuggestion[0] = suggestedDeviceInfo.get(0);
                        latch.countDown();
                    }

                    @Override
                    public void onSuggestionsCleared(@NonNull String suggestingPackageName) {}

                    @Override
                    public void onSuggestionsRequested() {}
                };

        runOnMain(
                () -> {
                    mMediaRouterUnderTest.registerDeviceSuggestionsUpdatesCallback(
                            callback, DirectExecutor.INSTANCE);
                    mMediaRouterUnderTest.setDeviceSuggestions(List.of(mMr2Route));
                });

        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertEquals(mMr2Route.getName(), receivedSuggestion[0].getDeviceDisplayName());
        assertEquals(mMr2Route.getId(), receivedSuggestion[0].getRouteId());
        assertEquals(mMr2Route.getDeviceType(), receivedSuggestion[0].getType());
        runOnMain(() -> mMediaRouterUnderTest.unregisterDeviceSuggestionsUpdatesCallback(callback));
    }

    @Test
    public void registerDeviceSuggestionsUpdatesCallback_getsCalledWhenDeviceSuggestionsAreCleared()
            throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        MediaRouter.DeviceSuggestionsUpdatesCallback callback =
                new MediaRouter.DeviceSuggestionsUpdatesCallback() {
                    @Override
                    public void onSuggestionsUpdated(
                            @NonNull String suggestingPackageName,
                            @NonNull List<SuggestedDeviceInfo> suggestedDeviceInfo) {}

                    @Override
                    public void onSuggestionsCleared(@NonNull String suggestingPackageName) {
                        latch.countDown();
                    }

                    @Override
                    public void onSuggestionsRequested() {}
                };

        runOnMain(
                () -> {
                    mMediaRouterUnderTest.registerDeviceSuggestionsUpdatesCallback(
                            callback, DirectExecutor.INSTANCE);
                    mMediaRouterUnderTest.setDeviceSuggestions(List.of(mMr2Route));
                    mMediaRouterUnderTest.clearDeviceSuggestions();
                });

        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        runOnMain(() -> mMediaRouterUnderTest.unregisterDeviceSuggestionsUpdatesCallback(callback));
    }

    @Test
    public void
            registerDeviceSuggestionsUpdatesCallback_withAnotherExecutor_isCalledOnLatestExecutor()
                    throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger callCount = new AtomicInteger(0);
        AtomicReference<String> callbackThread = new AtomicReference<>();
        MediaRouter.DeviceSuggestionsUpdatesCallback callback =
                new MediaRouter.DeviceSuggestionsUpdatesCallback() {
                    @Override
                    public void onSuggestionsUpdated(
                            @NonNull String suggestingPackageName,
                            @NonNull List<SuggestedDeviceInfo> suggestedDeviceInfo) {
                        callbackThread.set(Thread.currentThread().getName());
                        callCount.incrementAndGet();
                        latch.countDown();
                    }

                    @Override
                    public void onSuggestionsCleared(@NonNull String suggestingPackageName) {}

                    @Override
                    public void onSuggestionsRequested() {}
                };
        ExecutorService initialExecutor =
                Executors.newSingleThreadExecutor(r -> new Thread(r, "InitialExecutor"));
        ExecutorService newExecutor =
                Executors.newSingleThreadExecutor(r -> new Thread(r, "NewExecutor"));

        try {
            runOnMain(
                    () -> {
                        mMediaRouterUnderTest.registerDeviceSuggestionsUpdatesCallback(
                                callback, initialExecutor);
                        mMediaRouterUnderTest.registerDeviceSuggestionsUpdatesCallback(
                                callback, newExecutor);
                        mMediaRouterUnderTest.setDeviceSuggestions(List.of(mMr2Route));
                    });

            assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            CountDownLatch flushLatch = new CountDownLatch(1);
            // Submit a dummy task to the initial executor and wait for it.
            // This ensures that if the callback was incorrectly queued on the initialExecutor,
            // it would have executed before we reach the assertions below.
            initialExecutor.submit(flushLatch::countDown);
            assertTrue(flushLatch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            assertEquals(1, callCount.get());
            assertEquals("NewExecutor", callbackThread.get());
        } finally {
            runOnMain(
                    () ->
                            mMediaRouterUnderTest.unregisterDeviceSuggestionsUpdatesCallback(
                                    callback));
            initialExecutor.shutdown();
            newExecutor.shutdown();
        }
    }

    @Test
    public void
            unregisterDeviceSuggestionsUpdatesCallback_doesNotGetCalledOnDeviceSuggestionsUpdate() {
        MediaRouter.DeviceSuggestionsUpdatesCallback callback =
                new MediaRouter.DeviceSuggestionsUpdatesCallback() {

                    @Override
                    public void onSuggestionsUpdated(
                            @NonNull String suggestingPackageName,
                            @NonNull List<SuggestedDeviceInfo> suggestedDeviceInfo) {
                        fail("onSuggestionsUpdated should not be called");
                    }

                    @Override
                    public void onSuggestionsCleared(@NonNull String suggestingPackageName) {}

                    @Override
                    public void onSuggestionsRequested() {}
                };

        runOnMain(
                () -> {
                    mMediaRouterUnderTest.registerDeviceSuggestionsUpdatesCallback(
                            callback, DirectExecutor.INSTANCE);
                    mMediaRouterUnderTest.unregisterDeviceSuggestionsUpdatesCallback(callback);
                    mMediaRouterUnderTest.setDeviceSuggestions(List.of(mMr2Route));
                });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static MediaRouter.@NonNull RouteInfo createMr2BackedRoute() {
        MediaRouter.ProviderInfo providerInfo =
                new MediaRouter.ProviderInfo(
                        MediaRouter.getGlobalRouter().getMediaRoute2ProviderForTesting(),
                        /* treatRouteDescriptorIdsAsUnique= */ true);
        MediaRouter.RouteInfo route =
                new MediaRouter.RouteInfo(
                        providerInfo,
                        /* descriptorId= */ ROUTE_ID,
                        /* uniqueId= */ ROUTE_ID);
        route.updateDescriptor(
                new MediaRouteDescriptor.Builder(ROUTE_ID, ROUTE_NAME)
                        .setDeviceType(MediaRouter.RouteInfo.DEVICE_TYPE_TV)
                        .build());
        return route;
    }

    private static void runOnMain(Runnable runnable) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(runnable);
    }
}
