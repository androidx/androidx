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

import static androidx.mediarouter.media.MediaRouteProviderProtocol.CLIENT_DATA_ROUTE_ID;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.CLIENT_MSG_REGISTER;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.DATA_KEY_DYNAMIC_ROUTE_DESCRIPTORS;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.DATA_KEY_GROUP_ROUTE_DESCRIPTOR;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_MSG_DESCRIPTOR_CHANGED;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_MSG_DYNAMIC_ROUTE_CREATED;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_MSG_DYNAMIC_ROUTE_DESCRIPTORS_CHANGED;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_MSG_REGISTERED;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_VERSION_CURRENT;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcelable;
import android.os.RemoteException;
import android.text.TextUtils;

import androidx.mediarouter.media.MediaRouteProvider.DynamicGroupRouteController;
import androidx.mediarouter.media.MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor;
import androidx.mediarouter.testing.MediaRouterTestHelper;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.filters.SmallTest;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Test for {@link RegisteredMediaRouteProvider}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RegisteredMediaRouteProviderTest {
    private static final String REMOTE_VALID_ROUTE_ID = "remote_valid_route";
    private static final String REMOTE_BAD_ROUTE_ID = "remote_bad_route";
    private static final String REMOTE_VALID_CATEGORY =
            "androidx.mediarouter.test.REMOTE_VALID_CATEGORY";
    private static final int TIMEOUT_MS = 5_000;

    private TestContext mContext;
    private RegisteredMediaRouteProvider mProvider;
    private Messenger mReceiveMessenger;
    private HandlerThread mServiceThread;

    @Before
    public void setUp() {
        Context appContext = ApplicationProvider.getApplicationContext();
        mContext = new TestContext(appContext);
        ComponentName componentName = new ComponentName(mContext, "FakeService");
        AtomicReference<Messenger> receiveMessengerRef = new AtomicReference<>();
        mServiceThread = new HandlerThread("FakeServiceThread");
        mServiceThread.start();
        Handler serviceHandler =
                new Handler(mServiceThread.getLooper()) {
                    @Override
                    public void handleMessage(@NonNull Message msg) {
                        if (msg.what == CLIENT_MSG_REGISTER) {
                            Message reply = Message.obtain();
                            reply.what = SERVICE_MSG_REGISTERED;
                            reply.arg1 = msg.arg1;
                            reply.arg2 = SERVICE_VERSION_CURRENT;
                            reply.obj =
                                    new MediaRouteProviderDescriptor.Builder().build().asBundle();
                            try {
                                msg.replyTo.send(reply);
                            } catch (RemoteException ignored) {
                            }
                            receiveMessengerRef.set(msg.replyTo);
                        }
                    }
                };
        Messenger serviceMessenger = new Messenger(serviceHandler);
        getInstrumentation()
                .runOnMainSync(
                        () -> {
                            mProvider = new RegisteredMediaRouteProvider(mContext, componentName);
                            mProvider.start();
                            mProvider.setDiscoveryRequest(
                                    new MediaRouteDiscoveryRequest(
                                            MediaRouteSelector.EMPTY, false));
                            mProvider.deliverDiscoveryRequestChanged();
                            mProvider.onServiceConnected(
                                    componentName, serviceMessenger.getBinder());
                        });
        PollingCheck.waitFor(3000, () -> receiveMessengerRef.get() != null);
        getInstrumentation().waitForIdleSync();
        mReceiveMessenger = receiveMessengerRef.get();
    }

    @After
    public void tearDown() {
        if (mProvider != null) {
            getInstrumentation().runOnMainSync(() -> mProvider.stop());
        }
        if (mServiceThread != null) {
            mServiceThread.quitSafely();
        }
    }

    @Test
    public void onDynamicGroupRouteControllerCreated_withUnsolicitedRequestId_doesNotCrash()
            throws Exception {
        Message msgWithData = Message.obtain();
        msgWithData.what = SERVICE_MSG_DYNAMIC_ROUTE_CREATED;
        msgWithData.arg1 = 999;
        Bundle data = new Bundle();
        data.putString(CLIENT_DATA_ROUTE_ID, "testRouteId");
        msgWithData.obj = data;
        Message msgWithNullData = Message.obtain();
        msgWithNullData.what = SERVICE_MSG_DYNAMIC_ROUTE_CREATED;
        msgWithNullData.arg1 = 999;

        mReceiveMessenger.send(msgWithData);
        mReceiveMessenger.send(msgWithNullData);
        getInstrumentation().waitForIdleSync();

        assertThat(mProvider.getDescriptor()).isNotNull();
    }

    @Test
    public void onDynamicRouteDescriptorsChanged_withNullOrEmptyDescriptors_doesNotCrash()
            throws Exception {
        Message msgNullBundle = Message.obtain();
        msgNullBundle.what = SERVICE_MSG_DYNAMIC_ROUTE_DESCRIPTORS_CHANGED;
        msgNullBundle.arg2 = 1;
        Message msgEmptyBundle = Message.obtain();
        msgEmptyBundle.what = SERVICE_MSG_DYNAMIC_ROUTE_DESCRIPTORS_CHANGED;
        msgEmptyBundle.arg2 = 1;
        msgEmptyBundle.obj = new Bundle();

        mReceiveMessenger.send(msgNullBundle);
        mReceiveMessenger.send(msgEmptyBundle);
        getInstrumentation().waitForIdleSync();

        assertThat(mProvider.getDescriptor()).isNotNull();
    }

    @Test
    public void dynamicRouteDescriptorFromBundle_withUnparcelablePayloads_doesNotThrow() {
        MediaRouteDescriptor memberRoute =
                new MediaRouteDescriptor.Builder("member_id", "Member Route").build();
        DynamicRouteDescriptor validDynamic =
                new DynamicRouteDescriptor.Builder(memberRoute)
                        .setSelectionState(DynamicRouteDescriptor.SELECTED)
                        .build();

        Bundle badRouteBundle =
                createUnparcelableRouteBundle("bad_member_id", "Bad Member");
        Bundle badNestedDynamicBundle =
                new DynamicRouteDescriptor.Builder(new MediaRouteDescriptor(badRouteBundle))
                        .build()
                        .toBundle();
        assertThat(
                        DynamicRouteDescriptor.fromBundle(
                                TestUtils.parcelAndReadWithBootClassLoader(badNestedDynamicBundle)))
                .isNull();

        Bundle badDirectDynamicBundle = new Bundle();
        badDirectDynamicBundle.putParcelable(
                DynamicRouteDescriptor.KEY_MEDIA_ROUTE_DESCRIPTOR, new TestUtils.TestParcelable());
        assertThat(
                        DynamicRouteDescriptor.fromBundle(
                                TestUtils.parcelAndReadWithBootClassLoader(badDirectDynamicBundle)))
                .isNull();

        Bundle extraTopLevelDynamicBundle = new Bundle(validDynamic.toBundle());
        extraTopLevelDynamicBundle.putParcelable("extra_key", new TestUtils.TestParcelable());
        DynamicRouteDescriptor parsedExtraTopLevel =
                DynamicRouteDescriptor.fromBundle(
                        TestUtils.parcelAndReadWithBootClassLoader(extraTopLevelDynamicBundle));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertThat(parsedExtraTopLevel).isNotNull();
            assertThat(parsedExtraTopLevel.getRouteDescriptor().getId()).isEqualTo("member_id");
        } else {
            assertThat(parsedExtraTopLevel).isNull();
        }
    }

    @Test
    public void onDynamicRouteDescriptorsChanged_withUnparcelableRoute_skipsBadEntry()
            throws Exception {
        MediaRouteDescriptor memberRoute =
                new MediaRouteDescriptor.Builder("member_id", "Member Route").build();
        AtomicReference<MediaRouteDescriptor> receivedGroupRef = new AtomicReference<>();
        AtomicReference<Collection<DynamicRouteDescriptor>> receivedRoutesRef =
                new AtomicReference<>();
        CountDownLatch routesChangedLatch = new CountDownLatch(1);
        int controllerId =
                createDynamicGroupController(
                        memberRoute, receivedGroupRef, receivedRoutesRef, routesChangedLatch);

        MediaRouteDescriptor groupRoute =
                new MediaRouteDescriptor.Builder("group_id", "Group Route").build();
        DynamicRouteDescriptor validDynamic =
                new DynamicRouteDescriptor.Builder(memberRoute)
                        .setSelectionState(DynamicRouteDescriptor.SELECTED)
                        .build();
        Bundle badRouteBundle =
                createUnparcelableRouteBundle("bad_member_id", "Bad Member");
        Bundle badDynamicBundle =
                new DynamicRouteDescriptor.Builder(new MediaRouteDescriptor(badRouteBundle))
                        .build()
                        .toBundle();

        sendDynamicRouteDescriptorsChanged(
                controllerId, groupRoute.asBundle(), validDynamic.toBundle(), badDynamicBundle);

        assertThat(routesChangedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(receivedGroupRef.get()).isNotNull();
        assertThat(receivedGroupRef.get().getId()).isEqualTo("group_id");
        assertThat(receivedRoutesRef.get()).hasSize(1);
        assertThat(receivedRoutesRef.get().iterator().next().getRouteDescriptor().getId())
                .isEqualTo("member_id");

        // An unparcelable group route descriptor should be ignored instead of throwing NPE.
        sendDynamicRouteDescriptorsChanged(controllerId, badRouteBundle, validDynamic.toBundle());
        getInstrumentation().waitForIdleSync();
        assertThat(receivedGroupRef.get().getId()).isEqualTo("group_id");
        assertThat(receivedRoutesRef.get()).hasSize(1);
        assertThat(receivedRoutesRef.get().iterator().next().getRouteDescriptor().getId())
                .isEqualTo("member_id");
    }

    @Test
    public void onDynamicRouteDescriptorsChanged_withMalformedOuterBundle_doesNotThrow()
            throws Exception {
        MediaRouteDescriptor memberRoute =
                new MediaRouteDescriptor.Builder("member_id", "Member Route").build();
        AtomicReference<MediaRouteDescriptor> receivedGroupRef = new AtomicReference<>();
        AtomicReference<Collection<DynamicRouteDescriptor>> receivedRoutesRef =
                new AtomicReference<>();
        CountDownLatch routesChangedLatch = new CountDownLatch(1);
        int controllerId =
                createDynamicGroupController(
                        memberRoute, receivedGroupRef, receivedRoutesRef, routesChangedLatch);

        MediaRouteDescriptor groupRoute =
                new MediaRouteDescriptor.Builder("group_id", "Group Route").build();
        DynamicRouteDescriptor validDynamic =
                new DynamicRouteDescriptor.Builder(memberRoute)
                        .setSelectionState(DynamicRouteDescriptor.SELECTED)
                        .build();

        sendDynamicRouteDescriptorsChanged(
                controllerId, groupRoute.asBundle(), validDynamic.toBundle());
        assertThat(routesChangedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();

        MediaRouteDescriptor badListGroupRoute =
                new MediaRouteDescriptor.Builder("bad_list_group_id", "Bad List Group").build();
        sendDynamicRouteDescriptorsChanged(
                controllerId, /* groupRouteDescriptor= */ null, validDynamic.toBundle());
        sendDynamicRouteDescriptorsChanged(
                controllerId, new TestUtils.TestParcelable(), validDynamic.toBundle());
        sendDynamicRouteDescriptorsChanged(controllerId, new Intent(), validDynamic.toBundle());
        sendDynamicRouteDescriptorsChanged(
                controllerId, badListGroupRoute.asBundle(), new TestUtils.TestParcelable());
        getInstrumentation().waitForIdleSync();
        assertThat(receivedGroupRef.get().getId()).isEqualTo("group_id");
        assertThat(receivedRoutesRef.get()).hasSize(1);
        assertThat(receivedRoutesRef.get().iterator().next().getRouteDescriptor().getId())
                .isEqualTo("member_id");

        MediaRouteDescriptor mixedGroupRoute =
                new MediaRouteDescriptor.Builder("mixed_group_id", "Mixed Group").build();
        sendDynamicRouteDescriptorsChanged(
                controllerId, mixedGroupRoute.asBundle(), validDynamic.toBundle(), new Intent());
        getInstrumentation().waitForIdleSync();
        // On API 34+, BundleCompat rejects the entire mismatched ArrayList (update ignored);
        // on API 33 and below, non-Bundle elements are skipped and valid routes are delivered.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertThat(receivedGroupRef.get().getId()).isEqualTo("group_id");
        } else {
            assertThat(receivedGroupRef.get().getId()).isEqualTo("mixed_group_id");
        }
        assertThat(receivedRoutesRef.get()).hasSize(1);
        assertThat(receivedRoutesRef.get().iterator().next().getRouteDescriptor().getId())
                .isEqualTo("member_id");
    }

    @Test
    public void onDescriptorChanged_withUnparcelableControlFilters_keepsValidRoutes()
            throws Exception {
        MediaRouteDescriptor validRoute =
                new MediaRouteDescriptor.Builder("valid_id", "Valid Route").build();
        Bundle badRouteBundle =
                createUnparcelableRouteBundle("bad_id", "Bad Route");

        Bundle descriptorBundle = new Bundle();
        descriptorBundle.putParcelableArrayList(
                MediaRouteProviderDescriptor.KEY_ROUTES,
                new ArrayList<>(Arrays.asList(validRoute.asBundle(), badRouteBundle)));

        Message msg = Message.obtain();
        msg.what = SERVICE_MSG_DESCRIPTOR_CHANGED;
        msg.obj = TestUtils.parcelAndReadWithBootClassLoader(descriptorBundle);

        mReceiveMessenger.send(msg);
        PollingCheck.waitFor(
                3000,
                () -> {
                    MediaRouteProviderDescriptor descriptor = mProvider.getDescriptor();
                    return descriptor != null && descriptor.getRoutes().size() == 1;
                });

        MediaRouteProviderDescriptor descriptor = mProvider.getDescriptor();
        assertThat(descriptor).isNotNull();
        assertThat(descriptor.isValid()).isTrue();
        assertThat(descriptor.getRoutes()).hasSize(1);
        assertThat(descriptor.getRoutes().get(0).getId()).isEqualTo("valid_id");
    }

    @Test
    @MediumTest
    public void remoteProcessProvider_withUnparcelableControlFilters_doesNotCrashMediaRouter()
            throws Exception {
        Context appContext = ApplicationProvider.getApplicationContext();
        AtomicReference<MediaRouter> routerRef = new AtomicReference<>();
        AtomicReference<RegisteredMediaRouteProvider> remoteProviderRef = new AtomicReference<>();
        CountDownLatch validRouteAddedLatch = new CountDownLatch(1);
        MediaRouteSelector selector =
                new MediaRouteSelector.Builder().addControlCategory(REMOTE_VALID_CATEGORY).build();
        MediaRouter.Callback callback =
                new MediaRouter.Callback() {
                    @Override
                    public void onRouteAdded(
                            @NonNull MediaRouter router, MediaRouter.@NonNull RouteInfo route) {
                        if (TextUtils.equals(route.getDescriptorId(), REMOTE_VALID_ROUTE_ID)) {
                            validRouteAddedLatch.countDown();
                        }
                    }
                };

        try {
            getInstrumentation()
                    .runOnMainSync(
                            () -> {
                                MediaRouter router = MediaRouter.getInstance(appContext);
                                routerRef.set(router);
                                router.addCallback(
                                        selector,
                                        callback,
                                        MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY
                                                | MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
                                RegisteredMediaRouteProvider remoteProvider =
                                        new RegisteredMediaRouteProvider(
                                                appContext,
                                                new ComponentName(
                                                        appContext,
                                                        RemoteBadDescriptorService.class));
                                remoteProviderRef.set(remoteProvider);
                                remoteProvider.start();
                                router.addProvider(remoteProvider);
                            });

            assertThat(validRouteAddedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
            getInstrumentation()
                    .runOnMainSync(
                            () -> {
                                MediaRouter router = routerRef.get();
                                boolean foundValid = false;
                                boolean foundBad = false;
                                for (MediaRouter.RouteInfo route : router.getRoutes()) {
                                    if (TextUtils.equals(
                                            route.getDescriptorId(), REMOTE_VALID_ROUTE_ID)) {
                                        foundValid = true;
                                    } else if (TextUtils.equals(
                                            route.getDescriptorId(), REMOTE_BAD_ROUTE_ID)) {
                                        foundBad = true;
                                    }
                                }
                                assertThat(foundValid).isTrue();
                                assertThat(foundBad).isFalse();
                            });
        } finally {
            getInstrumentation()
                    .runOnMainSync(
                            () -> {
                                MediaRouter router = routerRef.get();
                                RegisteredMediaRouteProvider remoteProvider =
                                        remoteProviderRef.get();
                                if (router != null) {
                                    router.removeCallback(callback);
                                    if (remoteProvider != null) {
                                        router.removeProvider(remoteProvider);
                                    }
                                }
                                if (remoteProvider != null) {
                                    remoteProvider.stop();
                                }
                                MediaRouterTestHelper.resetMediaRouter();
                            });
        }
    }

    /**
     * Separate-process service simulating a 3P {@code MediaRouteProviderService} that returns a
     * route with a custom {@link Parcelable} in {@code controlFilters} alongside a valid route.
     */
    public static final class RemoteBadDescriptorService extends Service {
        private Messenger mMessenger;

        @Override
        public void onCreate() {
            super.onCreate();
            mMessenger =
                    new Messenger(
                            new Handler(Looper.getMainLooper()) {
                                @Override
                                public void handleMessage(@NonNull Message msg) {
                                    if (msg.what == CLIENT_MSG_REGISTER && msg.replyTo != null) {
                                        IntentFilter validFilter = new IntentFilter();
                                        validFilter.addCategory(REMOTE_VALID_CATEGORY);
                                        MediaRouteDescriptor validRoute =
                                                new MediaRouteDescriptor.Builder(
                                                                REMOTE_VALID_ROUTE_ID,
                                                                "Remote Valid Route")
                                                        .addControlFilter(validFilter)
                                                        .build();

                                        MediaRouteDescriptor badRoute =
                                                new MediaRouteDescriptor(
                                                        createUnparcelableRouteBundle(
                                                                REMOTE_BAD_ROUTE_ID,
                                                                "Remote Bad Route"));

                                        Bundle descriptorBundle =
                                                new MediaRouteProviderDescriptor.Builder()
                                                        .addRoute(validRoute)
                                                        .addRoute(badRoute)
                                                        .build()
                                                        .asBundle();

                                        Message reply = Message.obtain();
                                        reply.what = SERVICE_MSG_REGISTERED;
                                        reply.arg1 = msg.arg1;
                                        reply.arg2 = SERVICE_VERSION_CURRENT;
                                        reply.obj = descriptorBundle;
                                        try {
                                            msg.replyTo.send(reply);
                                        } catch (RemoteException ignored) {
                                        }
                                    }
                                }
                            });
        }

        @Override
        public @Nullable IBinder onBind(@NonNull Intent intent) {
            return mMessenger.getBinder();
        }
    }

    private int createDynamicGroupController(
            MediaRouteDescriptor memberRoute,
            AtomicReference<MediaRouteDescriptor> receivedGroupRef,
            AtomicReference<Collection<DynamicRouteDescriptor>> receivedRoutesRef,
            CountDownLatch routesChangedLatch)
            throws Exception {
        Message descriptorMsg = Message.obtain();
        descriptorMsg.what = SERVICE_MSG_DESCRIPTOR_CHANGED;
        descriptorMsg.obj =
                new MediaRouteProviderDescriptor.Builder()
                        .addRoute(memberRoute)
                        .setSupportsDynamicGroupRoute(true)
                        .build()
                        .asBundle();
        mReceiveMessenger.send(descriptorMsg);
        PollingCheck.waitFor(
                3000,
                () ->
                        mProvider.getDescriptor() != null
                                && mProvider.getDescriptor().getRoutes().size() == 1);

        AtomicReference<DynamicGroupRouteController> controllerRef = new AtomicReference<>();
        getInstrumentation()
                .runOnMainSync(
                        () -> {
                            DynamicGroupRouteController controller =
                                    mProvider.onCreateDynamicGroupRouteController(
                                            memberRoute.getId(),
                                            MediaRouteProvider.RouteControllerOptions.EMPTY);
                            controllerRef.set(controller);
                            assertThat(controller).isNotNull();
                            controller.setOnDynamicRoutesChangedListener(
                                    Runnable::run,
                                    (ctrl, groupRoute, routes) -> {
                                        receivedGroupRef.set(groupRoute);
                                        receivedRoutesRef.set(routes);
                                        routesChangedLatch.countDown();
                                    });
                        });
        return ((RegisteredMediaRouteProvider.ControllerConnection) controllerRef.get())
                .getControllerId();
    }

    private void sendDynamicRouteDescriptorsChanged(
            int controllerId,
            @Nullable Parcelable groupRouteDescriptor,
            Parcelable... dynamicRouteDescriptors)
            throws RemoteException {
        Bundle bundle = new Bundle();
        if (groupRouteDescriptor != null) {
            bundle.putParcelable(DATA_KEY_GROUP_ROUTE_DESCRIPTOR, groupRouteDescriptor);
        }
        bundle.putParcelableArrayList(
                DATA_KEY_DYNAMIC_ROUTE_DESCRIPTORS,
                new ArrayList<>(Arrays.asList(dynamicRouteDescriptors)));
        Message msg = Message.obtain();
        msg.what = SERVICE_MSG_DYNAMIC_ROUTE_DESCRIPTORS_CHANGED;
        msg.arg2 = controllerId;
        msg.obj = TestUtils.parcelAndReadWithBootClassLoader(bundle);
        mReceiveMessenger.send(msg);
    }

    static Bundle createUnparcelableRouteBundle(String id, String name) {
        Bundle bundle = new MediaRouteDescriptor.Builder(id, name).build().asBundle();
        bundle.putParcelableArrayList(
                MediaRouteDescriptor.KEY_CONTROL_FILTERS,
                new ArrayList<>(Collections.singletonList(new TestUtils.TestParcelable())));
        return bundle;
    }

    private static class TestContext extends ContextWrapper {
        TestContext(Context base) {
            super(base);
        }

        @Override
        public boolean bindService(Intent service, ServiceConnection conn, int flags) {
            return true;
        }

        @Override
        public void unbindService(ServiceConnection conn) {}
    }
}
