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

import static androidx.test.core.app.ApplicationProvider.getApplicationContext;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.media.MediaRoute2Info;
import android.media.MediaRouter2;
import android.media.RoutingSessionInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Messenger;

import androidx.annotation.RequiresApi;
import androidx.core.os.BundleCompat;
import androidx.mediarouter.media.MediaRouteProvider.DynamicGroupRouteController;
import androidx.mediarouter.media.MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Tests for {@link MediaRoute2Provider}. */
@SmallTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
@RunWith(AndroidJUnit4.class)
public class MediaRoute2ProviderTest {
    private static final String FOREIGN_PARCELABLE_KEY = "foreign_parcelable_key";
    private static final String SESSION_ID = "test_session_id";
    private static final String ROUTE_ID_1 = "route_id_1";
    private static final String ROUTE_ID_2 = "route_id_2";
    private static final String ROUTE_ID_3 = "route_id_3";
    private static final String ROUTE_NAME_1 = "Route 1";
    private static final String ROUTE_NAME_2 = "Route 2";
    private static final String ROUTE_NAME_3 = "Route 3";
    private static final String EVENT_REFRESH_ROUTES = "refreshRoutes";
    private static final String EVENT_ON_SELECT_ROUTE = "onSelectRoute";

    @Test
    public void getMessengerFromRoutingController_withNullControllerOrHints_returnsNull() {
        assertNull(MediaRoute2Provider.getMessengerFromRoutingController(/* controller= */ null));

        MediaRouter2.RoutingController controller = mock(MediaRouter2.RoutingController.class);
        when(controller.getControlHints()).thenReturn(null);
        assertNull(MediaRoute2Provider.getMessengerFromRoutingController(controller));
    }

    @Test
    public void getMessengerFromRoutingController_withValidMessenger_returnsMessenger() {
        Messenger expectedMessenger = new Messenger(new Handler(Looper.getMainLooper()));
        Bundle controlHints = new Bundle();
        controlHints.putParcelable(MediaRouter2Utils.KEY_MESSENGER, expectedMessenger);
        MediaRouter2.RoutingController controller = mock(MediaRouter2.RoutingController.class);
        when(controller.getControlHints()).thenReturn(controlHints);

        assertEquals(
                expectedMessenger,
                MediaRoute2Provider.getMessengerFromRoutingController(controller));
    }

    @Test
    public void getMessengerFromRoutingController_withWrongType_returnsNull() {
        Bundle controlHints = new Bundle();
        controlHints.putParcelable(MediaRouter2Utils.KEY_MESSENGER, new Bundle());
        MediaRouter2.RoutingController controller = mock(MediaRouter2.RoutingController.class);
        when(controller.getControlHints()).thenReturn(controlHints);

        assertNull(MediaRoute2Provider.getMessengerFromRoutingController(controller));
    }

    @Test
    public void getMessengerFromRoutingController_withUnparcelableControlHints_returnsNull() {
        Bundle sourceHints = new Bundle();
        sourceHints.putParcelable(FOREIGN_PARCELABLE_KEY, new TestUtils.TestParcelable());
        sourceHints.putParcelable(MediaRouter2Utils.KEY_MESSENGER, new TestUtils.TestParcelable());
        Bundle unparcelableHints = TestUtils.parcelAndReadWithBootClassLoader(sourceHints);

        MediaRouter2.RoutingController controller = mock(MediaRouter2.RoutingController.class);
        when(controller.getControlHints()).thenReturn(unparcelableHints);

        assertNull(MediaRoute2Provider.getMessengerFromRoutingController(controller));

        // Verify the shared controlHints Bundle was not mutated or locked to the boot ClassLoader.
        unparcelableHints.setClassLoader(TestUtils.TestParcelable.class.getClassLoader());
        assertNotNull(
                BundleCompat.getParcelable(
                        unparcelableHints,
                        FOREIGN_PARCELABLE_KEY,
                        TestUtils.TestParcelable.class));
    }

    @Test
    @UiThreadTest
    public void onTransfer_whenFirstSelectedRouteMissing_refreshesRoutesBeforeSelecting() {
        Context context = getApplicationContext();
        MediaRoute2Info route1 = createRoute(ROUTE_ID_1, ROUTE_NAME_1);
        List<String> events = new ArrayList<>();
        RecordingCallback callback = new RecordingCallback(events);
        TestMediaRoute2Provider provider =
                new TestMediaRoute2Provider(
                        context,
                        callback,
                        /* initialKnownRoutes= */ Collections.emptyList(),
                        /* availableRoutes= */ Collections.singletonList(route1),
                        events);
        callback.mProvider = provider;

        MediaRouter2.RoutingController oldController = mock(MediaRouter2.RoutingController.class);
        MediaRouter2.RoutingController newController =
                createMockRoutingController(context, Collections.singletonList(route1));

        provider.mTransferCallback.onTransfer(oldController, newController);

        assertEquals(ROUTE_ID_1, callback.mSelectedRouteId);
        assertEquals(Arrays.asList(EVENT_REFRESH_ROUTES, EVENT_ON_SELECT_ROUTE), events);
        Map<String, DynamicRouteDescriptor> dynamicRoutes = callback.getDynamicRoutesById();
        assertEquals(1, dynamicRoutes.size());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_1).getSelectionState());
    }

    @Test
    @UiThreadTest
    public void onTransfer_whenLaterSelectedRoutesMissing_refreshesRoutesOnce() {
        Context context = getApplicationContext();
        MediaRoute2Info route1 = createRoute(ROUTE_ID_1, ROUTE_NAME_1);
        MediaRoute2Info route2 = createRoute(ROUTE_ID_2, ROUTE_NAME_2);
        MediaRoute2Info route3 = createRoute(ROUTE_ID_3, ROUTE_NAME_3);
        List<MediaRoute2Info> allRoutes = Arrays.asList(route1, route2, route3);

        List<String> events = new ArrayList<>();
        RecordingCallback callback = new RecordingCallback(events);
        TestMediaRoute2Provider provider =
                new TestMediaRoute2Provider(
                        context,
                        callback,
                        /* initialKnownRoutes= */ Collections.singletonList(route1),
                        /* availableRoutes= */ allRoutes,
                        events);
        callback.mProvider = provider;

        MediaRouter2.RoutingController oldController = mock(MediaRouter2.RoutingController.class);
        MediaRouter2.RoutingController newController =
                createMockRoutingController(context, allRoutes);

        provider.mTransferCallback.onTransfer(oldController, newController);

        assertEquals(ROUTE_ID_1, callback.mSelectedRouteId);
        assertEquals(Arrays.asList(EVENT_REFRESH_ROUTES, EVENT_ON_SELECT_ROUTE), events);
        Map<String, DynamicRouteDescriptor> dynamicRoutes = callback.getDynamicRoutesById();
        assertEquals(3, dynamicRoutes.size());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_1).getSelectionState());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_2).getSelectionState());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_3).getSelectionState());
    }

    @Test
    @UiThreadTest
    public void onTransfer_whenAllSelectedRoutesKnown_doesNotRefreshRoutes() {
        Context context = getApplicationContext();
        MediaRoute2Info route1 = createRoute(ROUTE_ID_1, ROUTE_NAME_1);
        MediaRoute2Info route2 = createRoute(ROUTE_ID_2, ROUTE_NAME_2);
        List<MediaRoute2Info> knownRoutes = Arrays.asList(route1, route2);

        List<String> events = new ArrayList<>();
        RecordingCallback callback = new RecordingCallback(events);
        TestMediaRoute2Provider provider =
                new TestMediaRoute2Provider(
                        context, callback, knownRoutes, knownRoutes, events);
        callback.mProvider = provider;

        MediaRouter2.RoutingController oldController = mock(MediaRouter2.RoutingController.class);
        MediaRouter2.RoutingController newController =
                createMockRoutingController(context, knownRoutes);

        provider.mTransferCallback.onTransfer(oldController, newController);

        assertEquals(ROUTE_ID_1, callback.mSelectedRouteId);
        assertEquals(Collections.singletonList(EVENT_ON_SELECT_ROUTE), events);
        Map<String, DynamicRouteDescriptor> dynamicRoutes = callback.getDynamicRoutesById();
        assertEquals(2, dynamicRoutes.size());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_1).getSelectionState());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_2).getSelectionState());
    }

    @Test
    @UiThreadTest
    public void setDynamicRouteDescriptors_whenNewMemberRoutesAppear_refreshesAndIncludesMembers() {
        Context context = getApplicationContext();
        MediaRoute2Info route1 = createRoute(ROUTE_ID_1, ROUTE_NAME_1);
        MediaRoute2Info route2 = createRoute(ROUTE_ID_2, ROUTE_NAME_2);
        MediaRoute2Info route3 = createRoute(ROUTE_ID_3, ROUTE_NAME_3);

        List<String> events = new ArrayList<>();
        RecordingCallback callback = new RecordingCallback(events);
        TestMediaRoute2Provider provider =
                new TestMediaRoute2Provider(
                        context,
                        callback,
                        /* initialKnownRoutes= */ Collections.singletonList(route1),
                        /* availableRoutes= */ Collections.singletonList(route1),
                        events);
        callback.mProvider = provider;

        MediaRouter2.RoutingController oldController = mock(MediaRouter2.RoutingController.class);
        MediaRouter2.RoutingController activeController =
                createMockRoutingController(context, Collections.singletonList(route1));
        provider.mTransferCallback.onTransfer(oldController, activeController);
        assertEquals(Collections.singletonList(EVENT_ON_SELECT_ROUTE), events);
        events.clear();

        // Simulate mid-session update (e.g., ControllerCallback#onControllerUpdated) where route2
        // and route3 are now part of the session before RouteCallback#onRoutesUpdated() fires.
        provider.mAvailableRoutes = Arrays.asList(route1, route2, route3);
        when(activeController.getSelectedRoutes()).thenReturn(Arrays.asList(route1, route2));
        when(activeController.getSelectableRoutes()).thenReturn(Collections.singletonList(route3));
        when(activeController.getDeselectableRoutes())
                .thenReturn(Collections.singletonList(route2));

        provider.setDynamicRouteDescriptors(activeController);

        assertEquals(Collections.singletonList(EVENT_REFRESH_ROUTES), events);
        Map<String, DynamicRouteDescriptor> dynamicRoutes = callback.getDynamicRoutesById();
        assertEquals(3, dynamicRoutes.size());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_1).getSelectionState());
        assertEquals(
                DynamicRouteDescriptor.SELECTED, dynamicRoutes.get(ROUTE_ID_2).getSelectionState());
        assertTrue(dynamicRoutes.get(ROUTE_ID_2).isUnselectable());
        assertEquals(
                DynamicRouteDescriptor.UNSELECTED,
                dynamicRoutes.get(ROUTE_ID_3).getSelectionState());
        assertTrue(dynamicRoutes.get(ROUTE_ID_3).isGroupable());
        assertFalse(dynamicRoutes.get(ROUTE_ID_3).isUnselectable());

        // Subsequent controller updates (e.g., volume changes) should not refresh again once known.
        provider.setDynamicRouteDescriptors(activeController);
        assertEquals(Collections.singletonList(EVENT_REFRESH_ROUTES), events);
    }

    @Test
    public void release_purgesQueuedStopCallbackAndClearsControllers() {
        Context context = getApplicationContext();
        MediaRoute2Info route1 = createRoute(ROUTE_ID_1, ROUTE_NAME_1);
        List<String> events = new ArrayList<>();
        RecordingCallback callback = new RecordingCallback(events);
        MediaRouter2.RoutingController oldController = mock(MediaRouter2.RoutingController.class);
        MediaRouter2.RoutingController activeController =
                createMockRoutingController(context, Collections.singletonList(route1));
        AtomicBoolean queuedStopRan = new AtomicBoolean(false);
        AtomicBoolean postReleaseCallbackRan = new AtomicBoolean(false);

        getInstrumentation()
                .runOnMainSync(
                        () -> {
                            List<MediaRoute2Info> routes = Collections.singletonList(route1);
                            TestMediaRoute2Provider provider =
                                    new TestMediaRoute2Provider(
                                            context, callback, routes, routes, events);
                            callback.mProvider = provider;

                            provider.mTransferCallback.onTransfer(oldController, activeController);
                            provider.mHandlerExecutor.execute(
                                    () -> {
                                        queuedStopRan.set(true);
                                        provider.mTransferCallback.onStop(activeController);
                                    });
                            provider.release();
                            // Verify post-release submissions are ignored and mControllerMap is
                            // cleared.
                            provider.mHandlerExecutor.execute(
                                    () -> postReleaseCallbackRan.set(true));
                            provider.mTransferCallback.onStop(activeController);
                        });

        // Drain the main looper to confirm neither queued nor post-release runnables executed.
        getInstrumentation().runOnMainSync(() -> {});
        assertFalse(queuedStopRan.get());
        assertFalse(postReleaseCallbackRan.get());
        assertEquals(0, callback.mReleaseControllerCount);
    }

    private static MediaRoute2Info createRoute(String id, String name) {
        return new MediaRoute2Info.Builder(id, name)
                .addFeature(MediaRoute2Info.FEATURE_REMOTE_PLAYBACK)
                .build();
    }

    private static MediaRouter2.RoutingController createMockRoutingController(
            Context context, List<MediaRoute2Info> selectedRoutes) {
        MediaRouter2.RoutingController controller = mock(MediaRouter2.RoutingController.class);
        when(controller.getId()).thenReturn(SESSION_ID);
        when(controller.getSelectedRoutes()).thenReturn(selectedRoutes);
        when(controller.getSelectableRoutes()).thenReturn(Collections.emptyList());
        when(controller.getDeselectableRoutes()).thenReturn(Collections.emptyList());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            RoutingSessionInfo.Builder sessionInfoBuilder =
                    new RoutingSessionInfo.Builder(SESSION_ID, context.getPackageName());
            for (MediaRoute2Info route : selectedRoutes) {
                sessionInfoBuilder.addSelectedRoute(route.getId());
            }
            Api34Impl.stubRoutingSessionInfo(controller, sessionInfoBuilder.build());
        }
        return controller;
    }

    private static final class RecordingCallback extends MediaRoute2Provider.Callback {
        private final List<String> mEvents;
        @Nullable TestMediaRoute2Provider mProvider;
        @Nullable String mSelectedRouteId;
        @Nullable Collection<DynamicRouteDescriptor> mLastDynamicRoutes;
        int mReleaseControllerCount;

        RecordingCallback(List<String> events) {
            mEvents = events;
        }

        @Override
        public void onSelectRoute(
                @NonNull String routeDescriptorId,
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource) {
            mSelectedRouteId = routeDescriptorId;
            mEvents.add(EVENT_ON_SELECT_ROUTE);
            if (mProvider != null) {
                DynamicGroupRouteController controller =
                        mProvider.onCreateDynamicGroupRouteController(
                                routeDescriptorId, MediaRouteProvider.RouteControllerOptions.EMPTY);
                assertNotNull(controller);
                controller.setOnDynamicRoutesChangedListener(
                        Runnable::run,
                        (groupController, groupRoute, dynamicRoutes) ->
                                mLastDynamicRoutes = dynamicRoutes);
            }
        }

        @Override
        public void onSelectFallbackRoute(
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource) {}

        @Override
        public void onReleaseController(
                MediaRouteProvider.@NonNull RouteController controller,
                @SelectionInfo.SelectionSource int selectionSource) {
            mReleaseControllerCount++;
        }

        Map<String, DynamicRouteDescriptor> getDynamicRoutesById() {
            assertNotNull(mLastDynamicRoutes);
            Map<String, DynamicRouteDescriptor> byId = new HashMap<>();
            for (DynamicRouteDescriptor descriptor : mLastDynamicRoutes) {
                byId.put(descriptor.getRouteDescriptor().getId(), descriptor);
            }
            return byId;
        }
    }

    private static final class TestMediaRoute2Provider extends MediaRoute2Provider {
        private final Map<String, MediaRoute2Info> mKnownRoutes = new HashMap<>();
        private final List<String> mEvents;
        List<MediaRoute2Info> mAvailableRoutes;

        TestMediaRoute2Provider(
                @NonNull Context context,
                @NonNull Callback callback,
                @NonNull List<MediaRoute2Info> initialKnownRoutes,
                @NonNull List<MediaRoute2Info> availableRoutes,
                @NonNull List<String> events) {
            super(context, callback);
            mAvailableRoutes = availableRoutes;
            mEvents = events;
            publishRoutes(initialKnownRoutes);
        }

        private void publishRoutes(@NonNull List<MediaRoute2Info> routes) {
            mKnownRoutes.clear();
            List<MediaRouteDescriptor> descriptors = new ArrayList<>();
            for (MediaRoute2Info route : routes) {
                mKnownRoutes.put(route.getId(), route);
                MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(route);
                if (descriptor != null) {
                    descriptors.add(descriptor);
                }
            }
            setDescriptor(
                    new MediaRouteProviderDescriptor.Builder()
                            .setSupportsDynamicGroupRoute(true)
                            .addRoutes(descriptors)
                            .build());
        }

        @Override
        @Nullable MediaRoute2Info getRouteById(@Nullable String routeId) {
            return routeId == null ? null : mKnownRoutes.get(routeId);
        }

        @Override
        protected void refreshRoutes() {
            mEvents.add(EVENT_REFRESH_ROUTES);
            publishRoutes(mAvailableRoutes);
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34Impl {
        private Api34Impl() {}

        static void stubRoutingSessionInfo(
                MediaRouter2.RoutingController controller, RoutingSessionInfo sessionInfo) {
            when(controller.getRoutingSessionInfo()).thenReturn(sessionInfo);
        }
    }
}
