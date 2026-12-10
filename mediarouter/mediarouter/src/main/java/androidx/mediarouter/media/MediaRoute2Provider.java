/*
 * Copyright 2020 The Android Open Source Project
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
import static androidx.mediarouter.media.MediaRouteProviderProtocol.CLIENT_DATA_VOLUME;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.CLIENT_MSG_ROUTE_CONTROL_REQUEST;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.CLIENT_MSG_SET_ROUTE_VOLUME;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.CLIENT_MSG_UPDATE_ROUTE_VOLUME;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_DATA_ERROR;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_MSG_CONTROL_REQUEST_FAILED;
import static androidx.mediarouter.media.MediaRouteProviderProtocol.SERVICE_MSG_CONTROL_REQUEST_SUCCEEDED;
import static androidx.mediarouter.media.MediaRouter.UNSELECT_REASON_ROUTE_CHANGED;

import android.content.Context;
import android.content.Intent;
import android.media.MediaRoute2Info;
import android.media.MediaRouter2;
import android.media.RoutingSessionInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.SparseArray;

import androidx.annotation.MainThread;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;
import androidx.core.os.BundleCompat;
import androidx.mediarouter.R;
import androidx.mediarouter.media.MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor;
import androidx.mediarouter.media.MediaRouter.ControlRequestCallback;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Provides non-system routes (and related RouteControllers) by using MediaRouter2. This provider is
 * added only when media transfer feature is enabled.
 */
@RequiresApi(Build.VERSION_CODES.R)
@SuppressWarnings({"unused", "ClassCanBeStatic"}) // TODO: Remove this.
class MediaRoute2Provider extends MediaRouteProvider
        implements GlobalMediaRouter.IDeviceSuggestionsImpl {
    static final String TAG = "MR2Provider";
    static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final String PACKAGE_NAME_SEPARATOR = "/";

    final MediaRouter2 mMediaRouter2;
    final Callback mCallback;
    private final Map<MediaRouter2.RoutingController, GroupRouteController> mControllerMap =
            new ArrayMap<>();
    private final MediaRouter2.RouteCallback mRouteCallback;
    @VisibleForTesting
    final MediaRouter2.TransferCallback mTransferCallback = new TransferCallback();
    private final MediaRouter2.ControllerCallback mControllerCallback = new ControllerCallback();
    private final Handler mHandler;
    @VisibleForTesting final Executor mHandlerExecutor;
    private boolean mMediaTransferRestrictedToSelfProviders;
    private List<MediaRoute2Info> mRoutes = new ArrayList<>();
    private final Map<String, String> mRouteIdToOriginalRouteIdMap = new ArrayMap<>();
    @Nullable private String mPendingTransferRouteId;
    private boolean mReleased;

    @SuppressWarnings({"SyntheticAccessor"})
    MediaRoute2Provider(@NonNull Context context, @NonNull Callback callback) {
        super(context);
        mMediaRouter2 = MediaRouter2.getInstance(context);
        mCallback = callback;

        mHandler = new Handler(Looper.getMainLooper());
        mHandlerExecutor =
                runnable ->
                        mHandler.post(
                                () -> {
                                    if (!mReleased) {
                                        runnable.run();
                                    }
                                });

        if (Build.VERSION.SDK_INT >= 34) {
            mRouteCallback = new RouteCallbackUpsideDownCake();
        } else {
            mRouteCallback = new RouteCallback();
        }
    }

    @Override
    public void onDiscoveryRequestChanged(@Nullable MediaRouteDiscoveryRequest request) {
        if (mReleased) {
            return;
        }
        if (MediaRouter.getGlobalCallbackCount() > 0) {
            request = updateDiscoveryRequest(request, MediaRouter.isTransferToLocalEnabled());

            mMediaRouter2.registerRouteCallback(mHandlerExecutor, mRouteCallback,
                    MediaRouter2Utils.toDiscoveryPreference(request));
            mMediaRouter2.registerTransferCallback(mHandlerExecutor, mTransferCallback);
            mMediaRouter2.registerControllerCallback(mHandlerExecutor, mControllerCallback);
        } else {
            unregisterCallbacks();
        }
    }

    /**
     * Synchronously detaches this provider from {@link MediaRouter2} and discards any queued
     * callbacks. Once released, the provider ignores subsequent discovery request updates.
     */
    @MainThread
    /* package */ void release() {
        mReleased = true;
        unregisterCallbacks();
        mHandler.removeCallbacksAndMessages(null);
        mControllerMap.clear();
    }

    private void unregisterCallbacks() {
        mMediaRouter2.unregisterRouteCallback(mRouteCallback);
        mMediaRouter2.unregisterTransferCallback(mTransferCallback);
        mMediaRouter2.unregisterControllerCallback(mControllerCallback);
    }

    @Override
    public @Nullable RouteController onCreateRouteController(@NonNull String routeId) {
        String originalRouteId = mRouteIdToOriginalRouteIdMap.get(routeId);
        return new MemberRouteController(originalRouteId, null);
    }

    @Override
    public @Nullable RouteController onCreateRouteController(@NonNull String routeId,
            @NonNull String routeGroupId) {
        String originalRouteId = mRouteIdToOriginalRouteIdMap.get(routeId);

        for (GroupRouteController groupRouteController : mControllerMap.values()) {
            if (TextUtils.equals(routeGroupId, groupRouteController.getGroupRouteId())) {
                return new MemberRouteController(originalRouteId, groupRouteController);
            }
        }
        Log.w(TAG, "Could not find the matching GroupRouteController. routeId=" + routeId
                + ", routeGroupId=" + routeGroupId);
        return new MemberRouteController(originalRouteId, null);
    }

    @Override
    public @Nullable DynamicGroupRouteController onCreateDynamicGroupRouteController(
            @NonNull String initialMemberRouteId,
            @NonNull RouteControllerOptions routeControllerOptions) {
        // The parent implementation of onCreateDynamicGroupRouteController(String,
        // RouteControllerOptions) calls onCreateDynamicGroupRouteController(String). We only need
        // to override either one of the onCreateDynamicGroupRouteController methods.
        for (Map.Entry<MediaRouter2.RoutingController, GroupRouteController> entry :
                mControllerMap.entrySet()) {
            GroupRouteController controller = entry.getValue();
            if (TextUtils.equals(initialMemberRouteId, controller.mInitialMemberRouteId)) {
                return controller;
            }
        }
        return null;
    }

    /* package */ void setMediaTransferRestrictedToSelfProviders(
            boolean mediaTransferRestrictedToSelfProviders) {
        mMediaTransferRestrictedToSelfProviders = mediaTransferRestrictedToSelfProviders;
        refreshRoutes();
    }

    @VisibleForTesting
    /* package */ boolean isMediaTransferRestrictedToSelfProviders() {
        return mMediaTransferRestrictedToSelfProviders;
    }

    public void transferTo(@NonNull String routeId) {
        MediaRoute2Info route = getRouteById(routeId);
        if (route == null) {
            Log.w(TAG, "transferTo: Specified route not found. routeId=" + routeId);
            return;
        }
        if (TextUtils.equals(mPendingTransferRouteId, routeId)) {
            Log.w(TAG, "Ignoring attempt to transfer to pending transfer route: " + route);
            return;
        }
        mPendingTransferRouteId = routeId;
        mMediaRouter2.transferTo(route);
    }

    protected void refreshRoutes() {
        // System routes should not be published by this provider.
        List<MediaRoute2Info> newRoutes = new ArrayList<>();
        Set<MediaRoute2Info> route2InfoSet = new ArraySet<>();
        for (MediaRoute2Info route : mMediaRouter2.getRoutes()) {
            // A route should be unique
            if (route == null || route2InfoSet.contains(route) || route.isSystemRoute()) {
                continue;
            }

            if (mMediaTransferRestrictedToSelfProviders) {
                // The routeId is created by Android framework with the provider's package name.
                boolean isRoutePublishedBySelfProviders =
                        route.getId()
                                .startsWith(getContext().getPackageName() + PACKAGE_NAME_SEPARATOR);
                if (!isRoutePublishedBySelfProviders) {
                    continue;
                }
            }

            route2InfoSet.add(route);

            // Not using new ArrayList(route2InfoSet) here for preserving the order.
            newRoutes.add(route);
        }

        if (newRoutes.equals(mRoutes)) {
            return;
        }
        mRoutes = newRoutes;

        mRouteIdToOriginalRouteIdMap.clear();
        for (MediaRoute2Info route : mRoutes) {
            String originalRouteId = MediaRouter2Utils.getOriginalRouteId(route);
            if (originalRouteId == null) {
                if (DEBUG) {
                    Log.d(TAG, "Cannot find the original route Id. route=" + route);
                }
                continue;
            }
            mRouteIdToOriginalRouteIdMap.put(route.getId(), originalRouteId);
        }

        List<MediaRouteDescriptor> routeDescriptors = new ArrayList<>();
        for (MediaRoute2Info route : mRoutes) {
            MediaRouteDescriptor descriptor = MediaRouter2Utils.toMediaRouteDescriptor(route);
            if (descriptor != null) {
                routeDescriptors.add(descriptor);
            }
        }
        MediaRouteProviderDescriptor descriptor = new MediaRouteProviderDescriptor.Builder()
                .setSupportsDynamicGroupRoute(true)
                .addRoutes(routeDescriptors)
                .build();
        setDescriptor(descriptor);
    }

    @Nullable MediaRoute2Info getRouteById(@Nullable String routeId) {
        if (routeId == null) {
            return null;
        }
        for (MediaRoute2Info route : mRoutes) {
            if (TextUtils.equals(route.getId(), routeId)) {
                return route;
            }
        }
        return null;
    }

    /**
     * Calls {@link #refreshRoutes()} if any route in {@code routes} is missing from
     * {@link #mRoutes}, returning {@code true} if a refresh was triggered.
     */
    private boolean refreshRoutesIfMissing(@NonNull List<MediaRoute2Info> routes) {
        for (MediaRoute2Info route : routes) {
            if (getRouteById(route.getId()) == null) {
                refreshRoutes();
                return true;
            }
        }
        return false;
    }

    private static @Nullable Bundle getControlHintsCopy(
            MediaRouter2.@Nullable RoutingController controller) {
        if (controller == null) {
            return null;
        }
        Bundle controlHints = controller.getControlHints();
        // RoutingController#getControlHints() returns the shared mControlHints Bundle in-place
        // (b/591768130). Copy before reading so unparceling with the boot ClassLoader does not
        // truncate it on API 30-32 or snapshot the boot ClassLoader into Parcel.LazyValue on
        // API 33-35 (b/382633789).
        return controlHints == null ? null : new Bundle(controlHints);
    }

    static @Nullable Messenger getMessengerFromRoutingController(
            MediaRouter2.@Nullable RoutingController controller) {
        Bundle controlHints = getControlHintsCopy(controller);
        if (controlHints == null) {
            return null;
        }
        try {
            return BundleCompat.getParcelable(
                    controlHints, MediaRouter2Utils.KEY_MESSENGER, Messenger.class);
        } catch (Exception ex) {
            if (DEBUG) {
                Log.d(TAG, "Exception while unparceling control hints for messenger.", ex);
            }
            return null;
        }
    }

    static @Nullable String getSessionIdForRouteController(@Nullable RouteController controller) {
        if (!(controller instanceof GroupRouteController)) {
            return null;
        }
        MediaRouter2.RoutingController routingController =
                ((GroupRouteController) controller).mRoutingController;
        return (routingController == null) ? null : routingController.getId();
    }

    void setDynamicRouteDescriptors(MediaRouter2.RoutingController routingController) {
        GroupRouteController controller = mControllerMap.get(routingController);
        if (controller == null) {
            Log.w(TAG, "setDynamicRouteDescriptors: No matching routeController found. "
                    + "routingController=" + routingController);
            return;
        }

        List<MediaRoute2Info> selectedRoutes = routingController.getSelectedRoutes();
        if (selectedRoutes.isEmpty()) {
            Log.w(TAG, "setDynamicRouteDescriptors: No selected routes. This may happen "
                    + "when the selected routes become invalid."
                    + "routingController=" + routingController);
            return;
        }
        List<String> selectedRouteIds = MediaRouter2Utils.getRouteIds(selectedRoutes);
        MediaRouteDescriptor initialRouteDescriptor =
                MediaRouter2Utils.toMediaRouteDescriptor(selectedRoutes.get(0));

        MediaRouteDescriptor groupDescriptor = null;
        Bundle controlHints = getControlHintsCopy(routingController);
        String groupRouteName = null;
        try {
            if (controlHints != null) {
                String sessionName = controlHints.getString(MediaRouter2Utils.KEY_SESSION_NAME);
                if (!TextUtils.isEmpty(sessionName)) {
                    groupRouteName = sessionName;
                }
                Bundle groupRouteBundle = controlHints.getBundle(MediaRouter2Utils.KEY_GROUP_ROUTE);
                if (groupRouteBundle != null) {
                    groupDescriptor = MediaRouteDescriptor.fromBundle(groupRouteBundle);
                }
            }
        } catch (Exception ex) {
            if (DEBUG) {
                Log.d(TAG, "Exception while unparceling control hints.", ex);
            }
        }

        // Create or update the group route descriptor.
        MediaRouteDescriptor.Builder groupDescriptorBuilder;
        if (groupDescriptor != null) {
            groupDescriptorBuilder = new MediaRouteDescriptor.Builder(groupDescriptor);
        } else if (controller.mServiceMessenger == null) {
            // Non-AndroidX session: derive descriptor from the routing session and selected routes.
            if (TextUtils.isEmpty(groupRouteName)
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                CharSequence sessionName =
                        Api34Impl.getRoutingSessionInfo(routingController).getName();
                if (!TextUtils.isEmpty(sessionName)) {
                    groupRouteName = sessionName.toString();
                }
            }
            boolean isSingleRoute = selectedRoutes.size() == 1;
            if (TextUtils.isEmpty(groupRouteName)) {
                groupRouteName =
                        isSingleRoute
                                ? initialRouteDescriptor.getName()
                                : getContext().getString(R.string.mr_dialog_default_group_name);
            }
            if (isSingleRoute) {
                groupDescriptorBuilder =
                        new MediaRouteDescriptor.Builder(initialRouteDescriptor)
                                .setId(routingController.getId())
                                .setName(groupRouteName)
                                .setConnectionState(
                                        MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED);
            } else {
                groupDescriptorBuilder =
                        new MediaRouteDescriptor.Builder(routingController.getId(), groupRouteName)
                                .setConnectionState(
                                        MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED)
                                .setPlaybackType(MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE)
                                .setDeviceType(MediaRouter.RouteInfo.DEVICE_TYPE_GROUP);
            }
        } else {
            // AndroidX session without KEY_GROUP_ROUTE (e.g., deprecated 1-arg
            // notifyDynamicRoutesChanged).
            if (TextUtils.isEmpty(groupRouteName)) {
                groupRouteName = getContext().getString(R.string.mr_dialog_default_group_name);
            }
            groupDescriptorBuilder =
                    new MediaRouteDescriptor.Builder(routingController.getId(), groupRouteName)
                            .setConnectionState(MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED)
                            .setPlaybackType(MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE);
        }
        groupDescriptor =
                groupDescriptorBuilder
                        .setRoutingControllerId(routingController.getId())
                        .setVolume(routingController.getVolume())
                        .setVolumeMax(routingController.getVolumeMax())
                        .setVolumeHandling(routingController.getVolumeHandling())
                        .clearControlFilters()
                        .addControlFilters(initialRouteDescriptor.getControlFilters())
                        .clearGroupMemberIds()
                        .addGroupMemberIds(selectedRouteIds)
                        .build();

        // Create dynamic route descriptors
        List<MediaRoute2Info> selectableRoutes = routingController.getSelectableRoutes();
        List<MediaRoute2Info> deselectableRoutes = routingController.getDeselectableRoutes();
        // onControllerUpdated() can arrive before RouteCallback#onRoutesUpdated(), which does not
        // re-call setDynamicRouteDescriptors(); refresh eagerly so getDescriptor() includes newly
        // visible session routes.
        if (!refreshRoutesIfMissing(selectedRoutes) && !refreshRoutesIfMissing(selectableRoutes)) {
            refreshRoutesIfMissing(deselectableRoutes);
        }
        List<String> selectableRouteIds = MediaRouter2Utils.getRouteIds(selectableRoutes);
        List<String> deselectableRouteIds = MediaRouter2Utils.getRouteIds(deselectableRoutes);

        MediaRouteProviderDescriptor providerDescriptor = getDescriptor();
        if (providerDescriptor == null) {
            Log.w(TAG, "setDynamicRouteDescriptors: providerDescriptor is not set.");
            return;
        }

        List<DynamicRouteDescriptor> dynamicRouteDescriptors = new ArrayList<>();
        List<MediaRouteDescriptor> routeDescriptors = providerDescriptor.getRoutes();
        if (!routeDescriptors.isEmpty()) {
            for (MediaRouteDescriptor descriptor: routeDescriptors) {
                String routeId = descriptor.getId();
                DynamicRouteDescriptor.Builder builder =
                        new DynamicRouteDescriptor.Builder(descriptor)
                                .setSelectionState(selectedRouteIds.contains(routeId)
                                        ? DynamicRouteDescriptor.SELECTED
                                        : DynamicRouteDescriptor.UNSELECTED)
                                .setIsGroupable(selectableRouteIds.contains(routeId))
                                .setIsUnselectable(deselectableRouteIds.contains(routeId))
                                .setIsTransferable(true);
                dynamicRouteDescriptors.add(builder.build());
            }
        }

        controller.setGroupRouteDescriptor(groupDescriptor);
        controller.notifyDynamicRoutesChanged(groupDescriptor, dynamicRouteDescriptors);
    }

    /**
     * Returns a new discovery request where {@link MediaControlIntent#CATEGORY_LIVE_AUDIO}
     * is added to (or removed from) the given request, based on whether the 'transfer to local'
     * feature is enabled.
     */
    private MediaRouteDiscoveryRequest updateDiscoveryRequest(
            @Nullable MediaRouteDiscoveryRequest request, boolean transferToLocalEnabled) {
        if (request == null) {
            request = new MediaRouteDiscoveryRequest(MediaRouteSelector.EMPTY, false);
        }

        List<String> controlCategories = request.getSelector().getControlCategories();

        if (transferToLocalEnabled) {
            // CATEGORY_LIVE_AUDIO should be added.
            if (!controlCategories.contains(MediaControlIntent.CATEGORY_LIVE_AUDIO)) {
                controlCategories.add(MediaControlIntent.CATEGORY_LIVE_AUDIO);
            }
        } else {
            // CATEGORY_LIVE_AUDIO should be removed.
            controlCategories.remove(MediaControlIntent.CATEGORY_LIVE_AUDIO);
        }

        MediaRouteSelector selector = new MediaRouteSelector.Builder()
                .addControlCategories(controlCategories)
                .build();
        return new MediaRouteDiscoveryRequest(selector, request.isActiveScan());
    }

    /* package */ void setRouteListingPreference(
            @Nullable RouteListingPreference routeListingPreference) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Api34Impl.setPlatformRouteListingPreference(
                    mMediaRouter2,
                    routeListingPreference != null
                            ? routeListingPreference.toPlatformRouteListingPreference()
                            : null);
        }
    }

    @RequiresApi(api = Build.VERSION_CODES_FULL.BAKLAVA_1)
    @Override
    public void setDeviceSuggestions(@NonNull List<SuggestedDeviceInfo> deviceSuggestions) {
        MediaRoute2Provider.Api36Impl.setPlatformDeviceSuggestions(
                mMediaRouter2,
                deviceSuggestions.stream()
                        .map(MediaRouter2Utils.Api36Impl::toFwkSuggestedDeviceInfo)
                        .toList());
    }

    @RequiresApi(api = Build.VERSION_CODES_FULL.BAKLAVA_1)
    @Override
    public void clearDeviceSuggestions() {
        MediaRoute2Provider.Api36Impl.clearPlatformDeviceSuggestions(mMediaRouter2);
    }

    @RequiresApi(api = Build.VERSION_CODES_FULL.BAKLAVA_1)
    @Override
    public Map<String, List<SuggestedDeviceInfo>> getDeviceSuggestions() {
        return MediaRoute2Provider.Api36Impl.getPlatformDeviceSuggestions(mMediaRouter2)
                .entrySet()
                .stream()
                .collect(
                        Collectors.toMap(
                                Map.Entry::getKey,
                                entry ->
                                        entry.getValue().stream()
                                                .map(
                                                        MediaRouter2Utils.Api36Impl
                                                                ::toAndroidXSuggestedDeviceInfo)
                                                .toList()));
    }

    @RequiresApi(api = Build.VERSION_CODES_FULL.BAKLAVA_1)
    @Override
    public void registerDeviceSuggestionsUpdatesCallback(
            MediaRouter.@NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback,
            @NonNull Executor executor) {
        MediaRoute2Provider.Api36Impl.registerDeviceSuggestionsUpdatesCallback(
                mMediaRouter2, executor, deviceSuggestionsUpdatesCallback);
    }

    @RequiresApi(api = Build.VERSION_CODES_FULL.BAKLAVA_1)
    @Override
    public void unregisterDeviceSuggestionsUpdatesCallback(
            MediaRouter.@NonNull DeviceSuggestionsUpdatesCallback
                    deviceSuggestionsUpdatesCallback) {
        MediaRoute2Provider.Api36Impl.unregisterDeviceSuggestionsUpdatesCallback(
                mMediaRouter2, deviceSuggestionsUpdatesCallback);
    }

    abstract static class Callback {
        public abstract void onSelectRoute(
                @NonNull String routeDescriptorId,
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource);

        public abstract void onSelectFallbackRoute(
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource);

        public abstract void onReleaseController(
                @NonNull RouteController controller,
                @SelectionInfo.SelectionSource int selectionSource);
    }

    private class RouteCallback extends MediaRouter2.RouteCallback {
        RouteCallback() {}

        @Override
        public void onRoutesAdded(@NonNull List<MediaRoute2Info> routes) {
            refreshRoutes();
        }

        @Override
        public void onRoutesRemoved(@NonNull List<MediaRoute2Info> routes) {
            refreshRoutes();
        }

        @Override
        public void onRoutesChanged(@NonNull List<MediaRoute2Info> routes) {
            refreshRoutes();
        }
    }

    private class RouteCallbackUpsideDownCake extends MediaRouter2.RouteCallback {

        @Override
        public void onRoutesUpdated(@NonNull List<MediaRoute2Info> routes) {
            refreshRoutes();
        }
    }

    private class TransferCallback extends MediaRouter2.TransferCallback {

        @Override
        public void onTransfer(MediaRouter2.@NonNull RoutingController oldController,
                MediaRouter2.@NonNull RoutingController newController) {
            @SelectionInfo.SelectionSource int selectionSource;
            if (Build.VERSION.SDK_INT >= 35) {
                selectionSource = Api35Impl.getSelectionSource(newController);
            } else {
                // Before API 35, there's no way in MR2 to differentiate between provider-initiated
                // transfers and system-initiated transfers. We consider it an app transfer if there
                // is a pending transfer route.
                selectionSource =
                        mPendingTransferRouteId != null
                                ? SelectionInfo.SELECTION_SOURCE_APP
                                : SelectionInfo.SELECTION_SOURCE_SYSTEM;
            }
            mPendingTransferRouteId = null;

            mControllerMap.remove(oldController);
            if (newController == mMediaRouter2.getSystemController()) {
                mCallback.onSelectFallbackRoute(UNSELECT_REASON_ROUTE_CHANGED, selectionSource);
            } else {
                List<MediaRoute2Info> selectedRoutes = newController.getSelectedRoutes();
                if (selectedRoutes.isEmpty()) {
                    Log.w(TAG, "Selected routes are empty. This shouldn't happen.");
                    return;
                }
                // TODO: Handle the case that the initial member is a group
                String routeId = selectedRoutes.get(0).getId();
                // onTransfer() can arrive before RouteCallback#onRoutesUpdated(); refresh before
                // onSelectRoute() so GlobalMediaRouter's lookup-miss catch-up observes the target
                // route.
                refreshRoutesIfMissing(selectedRoutes);
                GroupRouteController controller = new GroupRouteController(newController, routeId);
                mControllerMap.put(newController, controller);
                mCallback.onSelectRoute(routeId, UNSELECT_REASON_ROUTE_CHANGED, selectionSource);
                setDynamicRouteDescriptors(newController);
            }
        }

        @Override
        public void onTransferFailure(@NonNull MediaRoute2Info requestedRoute) {
            mPendingTransferRouteId = null;
            Log.w(TAG, "Transfer failed. requestedRoute=" + requestedRoute);
        }

        @Override
        public void onStop(MediaRouter2.@NonNull RoutingController routingController) {
            @SelectionInfo.SelectionSource
            int selectionSource = SelectionInfo.SELECTION_SOURCE_SYSTEM;
            // We don't call stop() so it must be the system. There's the possibility of the app
            // calling MediaRouter2.stop() directly, but in that case there's no API that would
            // tell us that they blindsided AndroidX MediaRouter.
            mPendingTransferRouteId = null;
            RouteController routeController = mControllerMap.remove(routingController);
            if (routeController != null) {
                mCallback.onReleaseController(routeController, selectionSource);
            } else {
                Log.w(TAG, "onStop: No matching routeController found. routingController="
                        + routingController);
            }
        }
    }

    private class ControllerCallback extends MediaRouter2.ControllerCallback {
        ControllerCallback() {}

        @Override
        public void onControllerUpdated(MediaRouter2.@NonNull RoutingController routingController) {
            setDynamicRouteDescriptors(routingController);
        }
    }

    private class MemberRouteController extends RouteController {
        final String mOriginalRouteId;
        final GroupRouteController mGroupRouteController;

        MemberRouteController(@Nullable String originalRouteId,
                @Nullable GroupRouteController groupRouteController) {
            mOriginalRouteId = originalRouteId;
            mGroupRouteController = groupRouteController;
        }

        @Override
        public void onSetVolume(int volume) {
            // TODO: Unhide MediaRouter2#setRouteVolume() and use it in Android S+
            if (mOriginalRouteId == null || mGroupRouteController == null) {
                return;
            }
            mGroupRouteController.setMemberRouteVolume(mOriginalRouteId, volume);
        }

        @Override
        public void onUpdateVolume(int delta) {
            // TODO: Unhide MediaRouter2#setRouteVolume() and use it in Android S+
            if (mOriginalRouteId == null || mGroupRouteController == null) {
                return;
            }
            mGroupRouteController.updateMemberRouteVolume(mOriginalRouteId, delta);
        }
    }

    private class GroupRouteController extends DynamicGroupRouteController {
        // Time to clear mOptimisticVolume
        private static final long OPTIMISTIC_VOLUME_TIMEOUT_MS = 1_000;

        final String mInitialMemberRouteId;
        final MediaRouter2.RoutingController mRoutingController;
        final @Nullable Messenger mServiceMessenger;
        final @Nullable Messenger mReceiveMessenger;
        final SparseArray<ControlRequestCallback> mPendingCallbacks = new SparseArray<>();
        final Handler mControllerHandler;
        AtomicInteger mNextRequestId = new AtomicInteger(1);

        private final Runnable mClearOptimisticVolumeRunnable = () -> mOptimisticVolume = -1;
        // The possible current volume set by the user recently or -1 if not.
        int mOptimisticVolume = -1;
        @Nullable MediaRouteDescriptor mGroupRouteDescriptor;

        GroupRouteController(MediaRouter2.@NonNull RoutingController routingController,
                @NonNull String initialMemberRouteId) {
            mRoutingController = routingController;
            mInitialMemberRouteId = initialMemberRouteId;
            mServiceMessenger = getMessengerFromRoutingController(routingController);
            mReceiveMessenger = mServiceMessenger == null ? null :
                    new Messenger(new ReceiveHandler());
            mControllerHandler = new Handler(Looper.getMainLooper());
        }

        public String getGroupRouteId() {
            return (mGroupRouteDescriptor != null) ? mGroupRouteDescriptor.getId()
                    : mRoutingController.getId();
        }

        @Override
        public void onSetVolume(int volume) {
            if (mRoutingController == null) {
                return;
            }
            mRoutingController.setVolume(volume);
            mOptimisticVolume = volume;
            scheduleClearOptimisticVolume();
        }

        @Override
        public void onUpdateVolume(int delta) {
            if (mRoutingController == null) {
                return;
            }
            int volumeBefore = mOptimisticVolume < 0 ? mRoutingController.getVolume() :
                    mOptimisticVolume;
            mOptimisticVolume = Math.max(0, Math.min(volumeBefore + delta,
                    mRoutingController.getVolumeMax()));
            mRoutingController.setVolume(mOptimisticVolume);
            scheduleClearOptimisticVolume();
        }

        @Override
        public boolean onControlRequest(@NonNull Intent intent,
                @Nullable ControlRequestCallback callback) {
            if (mRoutingController == null || mRoutingController.isReleased()
                    || mServiceMessenger == null) {
                return false;
            }

            int requestId = mNextRequestId.getAndIncrement();
            Message msg = Message.obtain();
            msg.what = CLIENT_MSG_ROUTE_CONTROL_REQUEST;
            msg.arg1 = requestId;
            msg.obj = intent;
            msg.replyTo = mReceiveMessenger;
            try {
                mServiceMessenger.send(msg);
                // TODO: Clear callbacks for unresponsive requests
                if (callback != null) {
                    mPendingCallbacks.put(requestId, callback);
                }
                return true;
            } catch (DeadObjectException ex) {
                // The service died.
            } catch (RemoteException ex) {
                Log.e(TAG, "Could not send control request to service.", ex);
            }
            return false;
        }

        @Override
        public void onRelease() {
            mRoutingController.release();
        }

        @Override
        public void onUpdateMemberRoutes(@Nullable List<String> routeIds) {
            // Assuming only one ID exist in the list
            if (routeIds == null || routeIds.isEmpty()) {
                Log.w(TAG, "onUpdateMemberRoutes: Ignoring null or empty routeIds.");
                return;
            }

            String routeId = routeIds.get(0);
            MediaRoute2Info route = getRouteById(routeId);
            if (route == null) {
                Log.w(TAG, "onUpdateMemberRoutes: Specified route not found. routeId=" + routeId);
                return;
            }

            mMediaRouter2.transferTo(route);
        }

        @Override
        public void onAddMemberRoute(@NonNull String routeId) {
            if (routeId == null || routeId.isEmpty()) {
                Log.w(TAG, "onAddMemberRoute: Ignoring null or empty routeId.");
                return;
            }

            MediaRoute2Info route = getRouteById(routeId);
            if (route == null) {
                Log.w(TAG, "onAddMemberRoute: Specified route not found. routeId=" + routeId);
                return;
            }

            mRoutingController.selectRoute(route);
        }

        @Override
        public void onRemoveMemberRoute(@NonNull String routeId) {
            if (routeId == null || routeId.isEmpty()) {
                Log.w(TAG, "onRemoveMemberRoute: Ignoring null or empty routeId.");
                return;
            }

            MediaRoute2Info route = getRouteById(routeId);
            if (route == null) {
                Log.w(TAG, "onRemoveMemberRoute: Specified route not found. routeId=" + routeId);
                return;
            }

            mRoutingController.deselectRoute(route);
        }

        private void scheduleClearOptimisticVolume() {
            mControllerHandler.removeCallbacks(mClearOptimisticVolumeRunnable);
            mControllerHandler.postDelayed(mClearOptimisticVolumeRunnable,
                    OPTIMISTIC_VOLUME_TIMEOUT_MS);
        }

        void setMemberRouteVolume(@NonNull String memberRouteOriginalId, int volume) {
            if (mRoutingController == null || mRoutingController.isReleased()
                    || mServiceMessenger == null) {
                return;
            }

            int requestId = mNextRequestId.getAndIncrement();
            Message msg = Message.obtain();
            msg.what = CLIENT_MSG_SET_ROUTE_VOLUME;
            msg.arg1 = requestId;

            Bundle data = new Bundle();
            data.putInt(CLIENT_DATA_VOLUME, volume);
            data.putString(CLIENT_DATA_ROUTE_ID, memberRouteOriginalId);
            msg.setData(data);

            msg.replyTo = mReceiveMessenger;
            try {
                mServiceMessenger.send(msg);
            } catch (DeadObjectException ex) {
                // The service died.
            } catch (RemoteException ex) {
                Log.e(TAG, "Could not send control request to service.", ex);
            }
        }

        void updateMemberRouteVolume(@NonNull String memberRouteOriginalId, int delta) {
            if (mRoutingController == null || mRoutingController.isReleased()
                    || mServiceMessenger == null) {
                return;
            }

            int requestId = mNextRequestId.getAndIncrement();
            Message msg = Message.obtain();
            msg.what = CLIENT_MSG_UPDATE_ROUTE_VOLUME;
            msg.arg1 = requestId;

            Bundle data = new Bundle();
            data.putInt(CLIENT_DATA_VOLUME, delta);
            data.putString(CLIENT_DATA_ROUTE_ID, memberRouteOriginalId);
            msg.setData(data);

            msg.replyTo = mReceiveMessenger;
            try {
                mServiceMessenger.send(msg);
            } catch (DeadObjectException ex) {
                // The service died.
            } catch (RemoteException ex) {
                Log.e(TAG, "Could not send control request to service.", ex);
            }
        }

        void setGroupRouteDescriptor(@NonNull MediaRouteDescriptor descriptor) {
            mGroupRouteDescriptor = descriptor;
        }

        class ReceiveHandler extends Handler {
            ReceiveHandler() {
                super(Looper.getMainLooper());
            }

            @Override
            public void handleMessage(Message msg) {
                final int what = msg.what;
                final int requestId = msg.arg1;
                final int arg = msg.arg2;
                final Object obj = msg.obj;
                final Bundle data = msg.peekData();

                ControlRequestCallback callback = mPendingCallbacks.get(requestId);
                if (callback == null) {
                    Log.w(TAG, "Pending callback not found for control request.");
                    return;
                }
                mPendingCallbacks.remove(requestId);

                switch (what) {
                    case SERVICE_MSG_CONTROL_REQUEST_SUCCEEDED:
                        callback.onResult((Bundle) obj);
                        break;
                    case SERVICE_MSG_CONTROL_REQUEST_FAILED:
                        String error = data == null ? null : data.getString(SERVICE_DATA_ERROR);
                        callback.onError(error, (Bundle) obj);
                        break;
                }
            }
        }
    }

    @RequiresApi(34)
    private static class Api34Impl {
        private Api34Impl() {
            // This class is not instantiable.
        }

        static void setPlatformRouteListingPreference(
                @NonNull MediaRouter2 mediaRouter2,
                android.media.@Nullable RouteListingPreference routeListingPreference) {
            mediaRouter2.setRouteListingPreference(routeListingPreference);
        }

        static @NonNull RoutingSessionInfo getRoutingSessionInfo(
                MediaRouter2.@NonNull RoutingController controller) {
            return controller.getRoutingSessionInfo();
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private static class Api36Impl {

        private static final Map<
                        MediaRouter.DeviceSuggestionsUpdatesCallback,
                        MediaRouter2.DeviceSuggestionsUpdatesCallback>
                mDeviceSuggestionsUpdatesCallbackMap = new ArrayMap<>();

        private Api36Impl() {
            // This class is not instantiable.
        }

        static @NonNull Map<String, List<android.media.SuggestedDeviceInfo>>
                getPlatformDeviceSuggestions(@NonNull MediaRouter2 mediaRouter2) {
            return mediaRouter2.getDeviceSuggestions();
        }

        static void setPlatformDeviceSuggestions(
                @NonNull MediaRouter2 mediaRouter2,
                @NonNull List<android.media.SuggestedDeviceInfo> deviceSuggestions) {
            mediaRouter2.setDeviceSuggestions(deviceSuggestions);
        }

        static void clearPlatformDeviceSuggestions(@NonNull MediaRouter2 mediaRouter2) {
            mediaRouter2.clearDeviceSuggestions();
        }

        static void registerDeviceSuggestionsUpdatesCallback(
                @NonNull MediaRouter2 mediaRouter2,
                @NonNull Executor executor,
                MediaRouter.@NonNull DeviceSuggestionsUpdatesCallback
                                deviceSuggestionsUpdatesCallback) {
            unregisterDeviceSuggestionsUpdatesCallback(
                    mediaRouter2, deviceSuggestionsUpdatesCallback);
            MediaRouter2.DeviceSuggestionsUpdatesCallback adapter;
            adapter =
                    new MediaRouter2.DeviceSuggestionsUpdatesCallback() {
                        @Override
                        public void onSuggestionsCleared(@NonNull String suggestingPackageName) {
                            deviceSuggestionsUpdatesCallback.onSuggestionsCleared(
                                    suggestingPackageName);
                        }

                        @Override
                        public void onSuggestionsRequested() {
                            deviceSuggestionsUpdatesCallback.onSuggestionsRequested();
                        }

                        @Override
                        public void onSuggestionsUpdated(
                                @NonNull String suggestingPackageName,
                                @NonNull
                                        List<android.media.SuggestedDeviceInfo>
                                                suggestedDeviceInfo) {
                            deviceSuggestionsUpdatesCallback.onSuggestionsUpdated(
                                    suggestingPackageName,
                                    suggestedDeviceInfo.stream()
                                            .map(
                                                    MediaRouter2Utils.Api36Impl
                                                            ::toAndroidXSuggestedDeviceInfo)
                                            .toList());
                        }
                    };

            mDeviceSuggestionsUpdatesCallbackMap.put(deviceSuggestionsUpdatesCallback, adapter);
            mediaRouter2.registerDeviceSuggestionsUpdatesCallback(executor, adapter);
        }

        static void unregisterDeviceSuggestionsUpdatesCallback(
                @NonNull MediaRouter2 mediaRouter2,
                MediaRouter.@NonNull DeviceSuggestionsUpdatesCallback
                                deviceSuggestionsUpdatesCallback) {
            MediaRouter2.DeviceSuggestionsUpdatesCallback adapter =
                    mDeviceSuggestionsUpdatesCallbackMap.remove(deviceSuggestionsUpdatesCallback);
            if (adapter == null) {
                Log.e(TAG, "DeviceSuggestionsUpdatesCallback not found for unregistering");
                return;
            }
            mediaRouter2.unregisterDeviceSuggestionsUpdatesCallback(adapter);
        }
    }

    @RequiresApi(35)
    private static final class Api35Impl {
        private Api35Impl() {}

        static @SelectionInfo.SelectionSource int getSelectionSource(
                MediaRouter2.RoutingController controller) {
            int reason = controller.getRoutingSessionInfo().getTransferReason();
            if (reason == android.media.RoutingSessionInfo.TRANSFER_REASON_APP) {
                return SelectionInfo.SELECTION_SOURCE_APP;
            } else if (reason == android.media.RoutingSessionInfo.TRANSFER_REASON_SYSTEM_REQUEST) {
                return SelectionInfo.SELECTION_SOURCE_SYSTEM;
            } else if (reason == android.media.RoutingSessionInfo.TRANSFER_REASON_FALLBACK) {
                return SelectionInfo.SELECTION_SOURCE_PROVIDER;
            }
            return SelectionInfo.SELECTION_SOURCE_UNKNOWN;
        }
    }
}
