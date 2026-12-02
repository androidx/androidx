/*
 * Copyright 2023 The Android Open Source Project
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

import static androidx.mediarouter.media.MediaRouter.AVAILABILITY_FLAG_IGNORE_DEFAULT_ROUTE;
import static androidx.mediarouter.media.MediaRouter.AVAILABILITY_FLAG_REQUIRE_MATCH;
import static androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_FORCE_DISCOVERY;
import static androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN;
import static androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.ADD_ROUTE_FAILED_REASON_ALREADY_IN_GROUP;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.ADD_ROUTE_FAILED_REASON_NOT_AVAILABLE_ROUTE_CONNECTION;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.ADD_ROUTE_FAILED_REASON_NOT_GROUPABLE;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.ADD_ROUTE_FAILED_REASON_UNSUPPORTED_FOR_GROUP_ROUTE;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.ADD_ROUTE_SUCCESSFUL;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.REMOVE_ROUTE_FAILED_REASON_LAST_ROUTE_IN_GROUP;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.REMOVE_ROUTE_FAILED_REASON_NOT_AVAILABLE_ROUTE_CONNECTION;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.REMOVE_ROUTE_FAILED_REASON_NOT_IN_GROUP;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.REMOVE_ROUTE_FAILED_REASON_NOT_UNSELECTABLE;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.REMOVE_ROUTE_FAILED_REASON_UNSUPPORTED_FOR_GROUP_ROUTE;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.REMOVE_ROUTE_SUCCESSFUL;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.UPDATE_ROUTES_FAILED_REASON_NOT_AVAILABLE_ROUTE_CONNECTION;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.UPDATE_ROUTES_FAILED_REASON_NOT_TRANSFERABLE;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.UPDATE_ROUTES_FAILED_REASON_UNSUPPORTED_FOR_GROUP_ROUTE;
import static androidx.mediarouter.media.MediaRouter.GroupRouteInfo.UPDATE_ROUTES_SUCCESSFUL;
import static androidx.mediarouter.media.MediaRouter.UNSELECT_REASON_DISCONNECTED;
import static androidx.mediarouter.media.MediaRouter.UNSELECT_REASON_ROUTE_CHANGED;
import static androidx.mediarouter.media.MediaRouter.UNSELECT_REASON_STOPPED;
import static androidx.mediarouter.media.MediaRouter.UNSELECT_REASON_UNKNOWN;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.support.v4.media.session.MediaSessionCompat;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.Display;

import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.core.app.ActivityManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.hardware.display.DisplayManagerCompat;
import androidx.core.util.Function;
import androidx.core.util.Pair;
import androidx.core.util.Preconditions;
import androidx.media.VolumeProviderCompat;
import androidx.mediarouter.media.MediaRouter.DeviceSuggestionsUpdatesCallback;

import com.google.common.util.concurrent.ListenableFuture;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Global state for the media router.
 *
 * <p>Media routes and media route providers are global to the process; their state and the bulk of
 * the media router implementation lives here.
 */
/* package */ final class GlobalMediaRouter
        implements PlatformMediaRouter1RouteProvider.SyncCallback,
                RegisteredMediaRouteProviderWatcher.Callback {

    static final String TAG = MediaRouter.TAG;
    static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    /**
     * Reference layer to mimic manifest {@link MediaTransferReceiver} configurations in the
     * manifest during testing.
     */
    @VisibleForTesting
    /* package */ static Function<Context, Boolean> sMediaTransferDeclarationChecker =
            MediaTransferReceiver::isDeclared;

    final CallbackHandler mCallbackHandler = new CallbackHandler();
    // A map from unique route ID to RouteController for the member routes in the currently
    // selected route group.
    final Map<String, MediaRouteProvider.RouteController> mRouteControllerMap = new HashMap<>();

    @VisibleForTesting
    RegisteredMediaRouteProviderWatcher mRegisteredProviderWatcher;
    MediaRouter.@Nullable RouteInfo mSelectedRoute;
    MediaRouteProvider.RouteController mSelectedRouteController;
    MediaRouter.OnPrepareTransferListener mOnPrepareTransferListener;
    MediaRouter.PrepareTransferNotifier mTransferNotifier;

    private final Context mApplicationContext;
    private final ArrayList<WeakReference<MediaRouter>> mRouters = new ArrayList<>();
    private final ArrayList<MediaRouter.RouteInfo> mRoutes = new ArrayList<>();
    private final Map<String, RouteConnection> mRouteIdToRouteConnectionMap = new HashMap<>();
    private final Map<Pair<String, String>, String> mUniqueIdMap = new HashMap<>();
    private final ArrayList<MediaRouter.ProviderInfo> mProviders = new ArrayList<>();
    private final ArrayList<RemoteControlClientRecord> mRemoteControlClients = new ArrayList<>();
    private final RemoteControlClientCompat.PlaybackInfo mPlaybackInfo =
            new RemoteControlClientCompat.PlaybackInfo();
    private final ProviderCallback mProviderCallback = new ProviderCallback();
    private final boolean mLowRam;
    private final boolean mTransferReceiverDeclared;

    private final boolean mUseMediaRouter2ForSystemRouting;
    private MediaRoute2Provider mMr2Provider;
    private final PlatformMediaRouter1RouteProvider mPlatformMediaRouter1RouteProvider;
    private DisplayManagerCompat mDisplayManager;
    private MediaRouterActiveScanThrottlingHelper mActiveScanThrottlingHelper;
    private MediaRouterParams mRouterParams;
    private MediaRouter.RouteInfo mDefaultRoute;
    private MediaRouter.RouteInfo mBluetoothRoute;
    // Represents a route that are requested to be selected asynchronously.
    private MediaRouter.RouteInfo mRequestedRoute;
    private MediaRouteProvider.RouteController mRequestedRouteController;
    private @SelectionInfo.SelectionSource int mRequestedRouteSource =
            SelectionInfo.SELECTION_SOURCE_UNKNOWN;
    private MediaRouteDiscoveryRequest mDiscoveryRequest;
    private MediaRouteDiscoveryRequest mDiscoveryRequestForMr2Provider;
    private int mCallbackCount;
    private MediaSessionRecord mMediaSession;
    private MediaSessionCompat mCompatSession;

    private final IDeviceSuggestionsImpl mDeviceSuggestionsImpl;

    /* package */ GlobalMediaRouter(Context applicationContext) {
        mApplicationContext = applicationContext;
        mLowRam =
                ActivityManagerCompat.isLowRamDevice(
                        (ActivityManager)
                                applicationContext.getSystemService(Context.ACTIVITY_SERVICE));

        mTransferReceiverDeclared =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        && sMediaTransferDeclarationChecker.apply(mApplicationContext);
        mUseMediaRouter2ForSystemRouting =
                SystemRoutingUsingMediaRouter2Receiver.isDeclared(mApplicationContext);

        if (DEBUG && mUseMediaRouter2ForSystemRouting) {
            // This is only added to skip the presubmit check for UnusedVariable
            // TODO: Remove it once mUseMediaRouter2ForSystemRouting is actually used
            Log.d(TAG, "Using MediaRouter2 for system routing");
        }

        mMr2Provider =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mTransferReceiverDeclared
                        ? new MediaRoute2Provider(mApplicationContext, new Mr2ProviderCallback())
                        : null;
        String packageName = mApplicationContext.getPackageName();
        Log.i(
                TAG,
                "GlobalMediaRouter init for "
                        + packageName
                        + ". MR2Provider enabled: "
                        + (mMr2Provider != null));

        // Add the platform media router 1 route provider for interoperating with the framework
        // android.media.MediaRouter. This one is special and receives synchronization messages
        // from the media router.
        mPlatformMediaRouter1RouteProvider =
                PlatformMediaRouter1RouteProvider.obtain(mApplicationContext, this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
                && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
                && mMr2Provider != null) {
            mDeviceSuggestionsImpl = mMr2Provider;
        } else {
            mDeviceSuggestionsImpl = new LocalDeviceSuggestionsImpl();
        }

        start();
    }

    private void start() {
        mActiveScanThrottlingHelper =
                new MediaRouterActiveScanThrottlingHelper(this::updateDiscoveryRequest);
        addProvider(
                mPlatformMediaRouter1RouteProvider, /* treatRouteDescriptorIdsAsUnique= */ true);
        if (mMr2Provider != null) {
            addProvider(mMr2Provider, /* treatRouteDescriptorIdsAsUnique= */ true);
        }

        // Start watching for routes published by registered media route
        // provider services.
        mRegisteredProviderWatcher =
                new RegisteredMediaRouteProviderWatcher(mApplicationContext, this);
        mRegisteredProviderWatcher.start();
    }

    /** See {@link MediaRouter#resetGlobalRouter()}. */
    /* package */ void reset() {
        mActiveScanThrottlingHelper.reset();

        setRouteListingPreference(null);
        setMediaSessionCompat(null);

        mRegisteredProviderWatcher.stop();

        for (RemoteControlClientRecord record : mRemoteControlClients) {
            record.disconnect();
        }
        for (MediaRouter.ProviderInfo providerInfo : mProviders) {
            MediaRouteProvider provider = providerInfo.mProviderInstance;
            provider.setCallback(null);
            provider.setDiscoveryRequest(null);
        }
        // The SDK check is required to satisfy NewApi lint; mMr2Provider is only non-null on R+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mMr2Provider != null) {
            mMr2Provider.release();
        }
        mProviders.clear();
        mCallbackHandler.removeCallbacksAndMessages(null);
    }

    /* package */ MediaRouter getRouter(Context context) {
        MediaRouter router;
        for (int i = mRouters.size(); --i >= 0; ) {
            router = mRouters.get(i).get();
            if (router == null) {
                mRouters.remove(i);
            } else if (router.mContext == context) {
                return router;
            }
        }
        router = new MediaRouter(context);
        mRouters.add(new WeakReference<>(router));
        return router;
    }

    /* package */ ContentResolver getContentResolver() {
        return mApplicationContext.getContentResolver();
    }

    /* package */ Display getDisplay(int displayId) {
        if (mDisplayManager == null) {
            mDisplayManager = DisplayManagerCompat.getInstance(mApplicationContext);
        }
        return mDisplayManager.getDisplay(displayId);
    }

    /* package */ void sendControlRequest(
            MediaRouter.RouteInfo route,
            Intent intent,
            MediaRouter.ControlRequestCallback callback) {
        MediaRouteProvider.RouteController controller = getRouteController(route);
        if (controller != null && controller.onControlRequest(intent, callback)) {
            return;
        }
        if (mTransferNotifier != null
                && route == mTransferNotifier.mToRoute
                && mTransferNotifier.mToRouteController != null) {
            if (mTransferNotifier.mToRouteController.onControlRequest(intent, callback)) {
                return;
            }
        }
        if (callback != null) {
            callback.onError(null, null);
        }
    }

    /* package */ void requestSetVolume(MediaRouter.RouteInfo route, int volume) {
        MediaRouteProvider.RouteController controller = getRouteController(route);
        if (controller != null) {
            controller.onSetVolume(volume);
        }
    }

    /* package */ void requestUpdateVolume(MediaRouter.RouteInfo route, int delta) {
        MediaRouteProvider.RouteController controller = getRouteController(route);
        if (controller != null) {
            controller.onUpdateVolume(delta);
        }
    }

    private MediaRouteProvider.@Nullable RouteController getRouteController(
            MediaRouter.RouteInfo route) {
        if (route == mSelectedRoute && mSelectedRouteController != null) {
            return mSelectedRouteController;
        }
        if (route instanceof MediaRouter.GroupRouteInfo) {
            MediaRouter.GroupRouteInfo groupRoute = (MediaRouter.GroupRouteInfo) route;
            if (groupRoute.isConnected()) {
                RouteConnection routeConnection = getRouteConnection(groupRoute);
                return (routeConnection != null) ? routeConnection.mController : null;
            }
        }
        MediaRouteProvider.RouteController controller = mRouteControllerMap.get(route.mUniqueId);
        if (controller != null) {
            return controller;
        }
        for (RouteConnection routeConnection : mRouteIdToRouteConnectionMap.values()) {
            controller = routeConnection.mRouteIdToMemberControllerMap.get(route.mUniqueId);
            if (controller != null) {
                break;
            }
        }
        return controller;
    }

    /* package */ MediaRouter.RouteInfo getRoute(String uniqueId) {
        for (MediaRouter.RouteInfo info : mRoutes) {
            if (info.mUniqueId.equals(uniqueId)) {
                return info;
            }
        }
        return null;
    }

    /* package */ List<MediaRouter.RouteInfo> getRoutes() {
        return mRoutes;
    }

    /* package */ @Nullable MediaRouterParams getRouterParams() {
        return mRouterParams;
    }

    // isMediaTransferEnabled() is true only on R+ device.
    @SuppressLint("NewApi")
    /* package */ void setRouterParams(@Nullable MediaRouterParams params) {
        String packageName = mApplicationContext.getPackageName();
        if (params != null) {
            Log.i(
                    TAG,
                    "setRouterParams: callingPackage="
                            + packageName
                            + ", dialogType="
                            + params.getDialogTypeString()
                            + ", mediaTransferReceiverEnabled="
                            + params.isMediaTransferReceiverEnabled()
                            + ", mediaTransferReceiverEnabledExplicitlySet="
                            + params.isMediaTransferReceiverEnabledExplicitlySet()
                            + ", outputSwitcherEnabled="
                            + params.isOutputSwitcherEnabled()
                            + ", transferToLocalEnabled="
                            + params.isTransferToLocalEnabled()
                            + ", mediaTransferRestrictedToSelfProviders="
                            + params.isMediaTransferRestrictedToSelfProviders()
                            + ", extras="
                            + params.getExtras());
        } else {
            Log.i(TAG, "setRouterParams: callingPackage=" + packageName + ", params=null");
        }
        MediaRouterParams oldParams = mRouterParams;
        mRouterParams = params;

        if (isMediaTransferEnabled()) {
            if (mMr2Provider == null) {
                mMr2Provider =
                        new MediaRoute2Provider(mApplicationContext, new Mr2ProviderCallback());
                addProvider(mMr2Provider, /* treatRouteDescriptorIdsAsUnique= */ true);
                // Make sure mDiscoveryRequestForMr2Provider is updated
                updateDiscoveryRequest();
            }
            boolean mediaTransferRestrictedToSelfProviders =
                    params != null && params.isMediaTransferRestrictedToSelfProviders();
            mMr2Provider.setMediaTransferRestrictedToSelfProviders(
                    mediaTransferRestrictedToSelfProviders);
            mRegisteredProviderWatcher.setMediaTransferRestrictedToSelfProviders(
                    mediaTransferRestrictedToSelfProviders);

            boolean oldTransferToLocalEnabled =
                    oldParams != null && oldParams.isTransferToLocalEnabled();
            boolean newTransferToLocalEnabled = params != null && params.isTransferToLocalEnabled();

            if (oldTransferToLocalEnabled != newTransferToLocalEnabled) {
                // Since the discovery request itself is not changed,
                // call setDiscoveryRequestInternal to avoid the equality check.
                mMr2Provider.setDiscoveryRequestInternal(mDiscoveryRequestForMr2Provider);
            }
        } else {
            if (mMr2Provider != null) {
                removeProvider(mMr2Provider);
                mMr2Provider.release();
                mMr2Provider = null;
                mDiscoveryRequestForMr2Provider = null;
                mRegisteredProviderWatcher.rescan();
            }
        }
        mCallbackHandler.post(CallbackHandler.MSG_ROUTER_PARAMS_CHANGED, params);
    }

    // mMr2Provider is not null only for R+ device.
    @SuppressLint("NewApi")
    /* package */ void setRouteListingPreference(
            @Nullable RouteListingPreference routeListingPreference) {
        if (mMr2Provider != null) {
            mMr2Provider.setRouteListingPreference(routeListingPreference);
        }
    }

    /* package */ void setDeviceSuggestions(@NonNull List<MediaRouter.RouteInfo> routes) {
        List<SuggestedDeviceInfo> validSuggestions = new ArrayList<>();
        for (MediaRouter.RouteInfo route : routes) {
            if (route.getProviderInstance() != mMr2Provider) {
                Log.w(
                        TAG,
                        "Dropping suggestion for route "
                                + route.getName()
                                + " because it is not backed by MediaRouter2.");
                continue;
            }
            SuggestedDeviceInfo.Builder builder =
                    new SuggestedDeviceInfo.Builder(
                            route.getName(), route.getId(), route.getDeviceType());
            if (route.getExtras() != null) {
                builder.setExtras(route.getExtras());
            }
            validSuggestions.add(builder.build());
        }
        mDeviceSuggestionsImpl.setDeviceSuggestions(validSuggestions);
    }

    /* package */ void clearDeviceSuggestions() {
        mDeviceSuggestionsImpl.clearDeviceSuggestions();
    }

    /* package */ Map<String, List<SuggestedDeviceInfo>> getDeviceSuggestions() {
        return mDeviceSuggestionsImpl.getDeviceSuggestions();
    }

    /* package */ void registerDeviceSuggestionsUpdatesCallback(
            @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback,
            @Nullable Executor executor) {
        if (executor == null) {
            executor = ContextCompat.getMainExecutor(mApplicationContext);
        }
        mDeviceSuggestionsImpl.registerDeviceSuggestionsUpdatesCallback(
                deviceSuggestionsUpdatesCallback, executor);
    }

    /* package */ void unregisterDeviceSuggestionsUpdatesCallback(
            @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback) {
        mDeviceSuggestionsImpl.unregisterDeviceSuggestionsUpdatesCallback(
                deviceSuggestionsUpdatesCallback);
    }

    /* package */ @NonNull List<MediaRouter.ProviderInfo> getProviders() {
        return mProviders;
    }

    /* package */ MediaRouter.@NonNull RouteInfo getDefaultRoute() {
        if (mDefaultRoute == null) {
            // This should never happen once the media router has been fully
            // initialized but it is good to check for the error in case there
            // is a bug in provider initialization.
            throw new IllegalStateException(
                    "There is no default route.  "
                            + "The media router has not yet been fully initialized.");
        }
        return mDefaultRoute;
    }

    /* package */ MediaRouter.RouteInfo getBluetoothRoute() {
        return mBluetoothRoute;
    }

    /* package */ MediaRouter.@NonNull RouteInfo getSelectedRoute() {
        if (mSelectedRoute == null) {
            // This should never happen once the media router has been fully
            // initialized but it is good to check for the error in case there
            // is a bug in provider initialization.
            throw new IllegalStateException(
                    "There is no currently selected route.  "
                            + "The media router has not yet been fully initialized.");
        }
        return mSelectedRoute;
    }

    /* package */ @NonNull List<MediaRouter.GroupRouteInfo> getConnectedGroupRoutes() {
        List<MediaRouter.GroupRouteInfo> connectedGroupRoutes = new ArrayList<>();
        for (RouteConnection routeConnection : mRouteIdToRouteConnectionMap.values()) {
            if (routeConnection.mGroupRoute != null) {
                connectedGroupRoutes.add(routeConnection.mGroupRoute);
            }
        }
        return connectedGroupRoutes;
    }

    private @Nullable RouteConnection getRouteConnection(
            MediaRouter.@NonNull GroupRouteInfo groupRoute) {
        for (RouteConnection routeConnection : mRouteIdToRouteConnectionMap.values()) {
            if (routeConnection.mGroupRoute == groupRoute) {
                return routeConnection;
            }
        }
        return null;
    }

    /* package */ void addRouteToSelectedGroup(MediaRouter.@NonNull RouteInfo route) {
        MediaRouter.GroupRouteInfo selectedGroupRoute = mSelectedRoute.asGroup();
        if (selectedGroupRoute == null) {
            Log.w(TAG, "Ignoring attempt to add a member route to a selected non-group route");
            return;
        }
        addRouteToGroup(selectedGroupRoute, route);
    }

    /* package */ void removeRouteFromSelectedGroup(MediaRouter.@NonNull RouteInfo route) {
        MediaRouter.GroupRouteInfo selectedGroupRoute = mSelectedRoute.asGroup();
        if (selectedGroupRoute == null) {
            Log.w(TAG, "Ignoring attempt to remove a member route from a selected non-group route");
            return;
        }
        removeRouteFromGroup(selectedGroupRoute, route);
    }

    /* package */ void transferToRoute(MediaRouter.@NonNull RouteInfo route) {
        MediaRouter.GroupRouteInfo selectedGroupRoute = mSelectedRoute.asGroup();
        if (selectedGroupRoute == null) {
            Log.w(TAG, "Ignoring attempt to transfer for a selected non-group route");
            return;
        }
        updateRoutesForGroup(selectedGroupRoute, Collections.singletonList(route));
    }

    @MediaRouter.GroupRouteInfo.AddRouteReason
    /* package */ int addRouteToGroup(
            MediaRouter.@NonNull GroupRouteInfo groupRoute,
            MediaRouter.@NonNull RouteInfo memberRoute) {
        if (!groupRoute.isGroupable(memberRoute)) {
            Log.w(TAG, "Ignoring attempt to add a non-groupable member route: " + memberRoute);
            return ADD_ROUTE_FAILED_REASON_NOT_GROUPABLE;
        }
        if (groupRoute.getSelectedRoutesInGroup().contains(memberRoute)) {
            Log.w(TAG, "Ignoring attempt to add an existing member route: " + memberRoute);
            return ADD_ROUTE_FAILED_REASON_ALREADY_IN_GROUP;
        }
        if (groupRoute.isSelected()) {
            if (!(mSelectedRouteController
                    instanceof MediaRouteProvider.DynamicGroupRouteController)) {
                throw new IllegalStateException(
                        "There is no currently selected dynamic group route.");
            }
            ((MediaRouteProvider.DynamicGroupRouteController) mSelectedRouteController)
                    .onAddMemberRoute(memberRoute.getDescriptorId());
        } else if (groupRoute.isConnected()) {
            RouteConnection routeConnection = getRouteConnection(groupRoute);
            if (routeConnection == null) {
                Log.w(
                        TAG,
                        "Ignoring attempt to add a route to a non-available connected route: "
                                + groupRoute);
                return ADD_ROUTE_FAILED_REASON_NOT_AVAILABLE_ROUTE_CONNECTION;
            }
            routeConnection.mController.onAddMemberRoute(memberRoute.getDescriptorId());
        } else {
            Log.w(
                    TAG,
                    "Ignoring attempt to add a route to an unsupported group route:" + groupRoute);
            return ADD_ROUTE_FAILED_REASON_UNSUPPORTED_FOR_GROUP_ROUTE;
        }
        return ADD_ROUTE_SUCCESSFUL;
    }

    @MediaRouter.GroupRouteInfo.RemoveRouteReason
    /* package */ int removeRouteFromGroup(
            MediaRouter.@NonNull GroupRouteInfo groupRoute,
            MediaRouter.@NonNull RouteInfo memberRoute) {
        if (!groupRoute.isUnselectable(memberRoute)) {
            Log.w(
                    TAG,
                    "Ignoring attempt to remove a non-unselectable member route: " + memberRoute);
            return REMOVE_ROUTE_FAILED_REASON_NOT_UNSELECTABLE;
        }
        if (!groupRoute.getSelectedRoutesInGroup().contains(memberRoute)) {
            Log.w(TAG, "Ignoring attempt to remove a non-in-group member route: " + memberRoute);
            return REMOVE_ROUTE_FAILED_REASON_NOT_IN_GROUP;
        }
        if (groupRoute.getSelectedRoutesInGroup().size() <= 1) {
            Log.w(TAG, "Ignoring attempt to remove the last member route.");
            return REMOVE_ROUTE_FAILED_REASON_LAST_ROUTE_IN_GROUP;
        }
        if (groupRoute.isSelected()) {
            if (!(mSelectedRouteController
                    instanceof MediaRouteProvider.DynamicGroupRouteController)) {
                throw new IllegalStateException(
                        "There is no currently selected dynamic group route.");
            }
            ((MediaRouteProvider.DynamicGroupRouteController) mSelectedRouteController)
                    .onRemoveMemberRoute(memberRoute.getDescriptorId());
        } else if (groupRoute.isConnected()) {
            RouteConnection routeConnection = getRouteConnection(groupRoute);
            if (routeConnection == null) {
                Log.w(
                        TAG,
                        "Ignoring attempt to update routes for a non-available connected route: "
                                + groupRoute);
                return REMOVE_ROUTE_FAILED_REASON_NOT_AVAILABLE_ROUTE_CONNECTION;
            }
            routeConnection.mController.onRemoveMemberRoute(memberRoute.getDescriptorId());
        } else {
            Log.w(
                    TAG,
                    "Ignoring attempt to remove a route from an unsupported group route:"
                            + groupRoute);
            return REMOVE_ROUTE_FAILED_REASON_UNSUPPORTED_FOR_GROUP_ROUTE;
        }
        return REMOVE_ROUTE_SUCCESSFUL;
    }

    @MediaRouter.GroupRouteInfo.UpdateRoutesReason
    /* package */ int updateRoutesForGroup(
            MediaRouter.@NonNull GroupRouteInfo groupRoute,
            @NonNull List<MediaRouter.RouteInfo> memberRoutes) {
        List<String> memberRouteDescriptorIds = new ArrayList<>();
        for (MediaRouter.RouteInfo route : memberRoutes) {
            if (!groupRoute.isTransferable(route)) {
                Log.w(
                        TAG,
                        "Ignoring attempt to update the group with a non-transferable route: "
                                + route);
                continue;
            }
            memberRouteDescriptorIds.add(route.getDescriptorId());
        }
        if (memberRouteDescriptorIds.isEmpty()) {
            Log.w(TAG, "Ignoring attempt to update the group with non-transferable routes");
            return UPDATE_ROUTES_FAILED_REASON_NOT_TRANSFERABLE;
        }
        if (groupRoute.isSelected()) {
            if (!(mSelectedRouteController
                    instanceof MediaRouteProvider.DynamicGroupRouteController)) {
                throw new IllegalStateException(
                        "There is no currently selected dynamic group route.");
            }
            ((MediaRouteProvider.DynamicGroupRouteController) mSelectedRouteController)
                    .onUpdateMemberRoutes(memberRouteDescriptorIds);
        } else if (groupRoute.isConnected()) {
            RouteConnection routeConnection = getRouteConnection(groupRoute);
            if (routeConnection == null) {
                Log.w(
                        TAG,
                        "Ignoring attempt to update routes for a non-available connected route: "
                                + groupRoute);
                return UPDATE_ROUTES_FAILED_REASON_NOT_AVAILABLE_ROUTE_CONNECTION;
            }
            routeConnection.mController.onUpdateMemberRoutes(memberRouteDescriptorIds);
        } else {
            Log.w(
                    TAG,
                    "Ignoring attempt to update routes for an unsupported group route:"
                            + groupRoute);
            return UPDATE_ROUTES_FAILED_REASON_UNSUPPORTED_FOR_GROUP_ROUTE;
        }
        return UPDATE_ROUTES_SUCCESSFUL;
    }

    /**
     * Selects the given {@link MediaRouter.RouteInfo route}.
     *
     * <p>This method does two things:
     *
     * <ul>
     *   <li>Updates the currently selected route ({@link #mSelectedRoute}).
     *   <li>Notifies the {@link MediaRouteProvider} that published the selected route of said
     *       selection. An exception to this is when {@code syncMediaRoute1Provider} is false, and
     *       the provider of the route is {@link PlatformMediaRouter1RouteProvider}. This is to
     *       prevent calling {@link android.media.MediaRouter#selectRoute} as a result of a {@link
     *       android.media.MediaRouter} callback. See b/294968421#comment59 for details.
     * </ul>
     *
     * @param route The {@link MediaRouter.RouteInfo} to select.
     * @param unselectReason The reason associated with the route selection.
     * @param syncMediaRoute1Provider Whether this selection should be passed through to {@link
     *     PlatformMediaRouter1RouteProvider}. Must only be true when called as a result of an
     *     explicit application route selection.
     */
    /* package */ void selectRoute(
            MediaRouter.@NonNull RouteInfo route,
            @MediaRouter.UnselectReason int unselectReason,
            @SelectionInfo.SelectionSource int selectionSource,
            boolean syncMediaRoute1Provider) {
        if (!mRoutes.contains(route)) {
            Log.w(TAG, "Ignoring attempt to select removed route: " + route);
            return;
        }
        if (!route.mEnabled) {
            Log.w(TAG, "Ignoring attempt to select disabled route: " + route);
            return;
        }
        if (isRouteSelected(route)) {
            Log.w(TAG, "Ignoring attempt to select selected route: " + route);
            return;
        }
        // Check whether the route comes from MediaRouter2. The SDK check is required to avoid a
        // lint error but is not needed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && route.getProviderInstance() == mMr2Provider
                && mSelectedRoute != route) {
            mMr2Provider.transferTo(route.getDescriptorId());
        } else {
            selectRouteInternal(route, unselectReason, selectionSource, syncMediaRoute1Provider);
        }
    }

    /* package */ void connectRoute(MediaRouter.@NonNull RouteInfo route) {
        if (!mRoutes.contains(route)) {
            Log.w(TAG, "connectRoute: Failed for removed route: " + route);
            notifyRouteConnectionFailed(route, MediaRouter.REASON_ROUTE_NOT_AVAILABLE);
            return;
        }
        if (!route.mEnabled) {
            Log.w(TAG, "connectRoute: Failed for disabled route: " + route);
            notifyRouteConnectionFailed(route, MediaRouter.REASON_ROUTE_NOT_ENABLED);
            return;
        }
        if (mSelectedRoute == route) {
            Log.w(TAG, "connectRoute: Ignoring for selected route: " + route);
            notifyRouteConnectionFailed(route, MediaRouter.REASON_REJECTED_FOR_SELECTED_ROUTE);
            return;
        }
        MediaRouter.ProviderInfo providerInfo = route.getProvider();
        if (!providerInfo.supportsDynamicGroup()) {
            Log.w(
                    TAG,
                    "connectRoute: Ignoring connection to non-dynamic provider: " + providerInfo);
            notifyRouteConnectionFailed(
                    route, MediaRouter.REASON_UNSUPPORTED_FOR_NON_DYNAMIC_CONTROLLER);
            return;
        }

        if (mRouteIdToRouteConnectionMap.containsKey(route.getId())) {
            // If there is an existing route connection, then do nothing.
            return;
        }

        MediaRouteProvider.DynamicGroupRouteController controller =
                route.getProviderInstance()
                        .onCreateDynamicGroupRouteController(
                                route.mDescriptorId,
                                new MediaRouteProvider.RouteControllerOptions.Builder()
                                        .setClientPackageName(mApplicationContext.getPackageName())
                                        .build());
        if (controller == null) {
            Log.w(TAG, "connectRoute: controller == null for : " + route);
            notifyRouteConnectionFailed(
                    route, MediaRouter.REASON_FAILED_TO_CREATE_DYNAMIC_GROUP_ROUTE_CONTROLLER);
            return;
        }
        RouteConnection routeConnection = new RouteConnection(route, controller);
        routeConnection.connect();
        mRouteIdToRouteConnectionMap.put(route.getId(), routeConnection);
    }

    /* package */ void disconnectRoute(MediaRouter.@NonNull RouteInfo route) {
        RouteConnection routeConnection = mRouteIdToRouteConnectionMap.get(route.getId());
        if (routeConnection != null) {
            routeConnection.disconnect();
            mRouteIdToRouteConnectionMap.remove(route.getId());
        }
    }

    private boolean isRouteSelected(MediaRouter.RouteInfo route) {
        if (mSelectedRoute == route) {
            return true;
        }
        MediaRouter.GroupRouteInfo selectedGroupRoute =
                (mSelectedRoute != null) ? mSelectedRoute.asGroup() : null;
        if (selectedGroupRoute != null
                && selectedGroupRoute.getSelectedRoutesInGroup().size() == 1) {
            int selectionState = selectedGroupRoute.getSelectionState(route);
            return selectionState
                            == MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor
                                    .SELECTED
                    || selectionState
                            == MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor
                                    .SELECTING;
        }
        return false;
    }

    private void notifyRouteConnectionFailed(
            MediaRouter.@NonNull RouteInfo route, @MediaRouter.DisconnectReason int reason) {
        mCallbackHandler.postRouteDisconnectedMessage(route, /* disconnectedRoute= */ null, reason);
    }

    /* package */ boolean isRouteAvailable(MediaRouteSelector selector, int flags) {
        if (selector.isEmpty()) {
            return false;
        }

        // On low-RAM devices, do not rely on actual discovery results unless asked to.
        if ((flags & AVAILABILITY_FLAG_REQUIRE_MATCH) == 0 && mLowRam) {
            return true;
        }

        boolean useOutputSwitcher =
                mRouterParams != null
                        && mRouterParams.isOutputSwitcherEnabled()
                        && isMediaTransferEnabled();
        // Check whether any existing routes match the selector.
        final int routeCount = mRoutes.size();
        for (int i = 0; i < routeCount; i++) {
            MediaRouter.RouteInfo route = mRoutes.get(i);
            if ((flags & AVAILABILITY_FLAG_IGNORE_DEFAULT_ROUTE) != 0
                    && route.isDefaultOrBluetooth()) {
                continue;
            }
            // When using the output switcher, we only care about MR2 routes and system routes.
            if (useOutputSwitcher
                    && !route.isDefaultOrBluetooth()
                    && route.getProviderInstance() != mMr2Provider) {
                continue;
            }
            if (route.matchesSelector(selector)) {
                return true;
            }
        }

        // It doesn't look like we can find a matching route right now.
        return false;
    }

    /* package */ void updateDiscoveryRequest() {
        // Combine all of the callback selectors and active scan flags.
        boolean discover = false;
        MediaRouteSelector.Builder builder = new MediaRouteSelector.Builder();
        mActiveScanThrottlingHelper.reset();

        int callbackCount = 0;
        for (int i = mRouters.size(); --i >= 0; ) {
            MediaRouter router = mRouters.get(i).get();
            if (router == null) {
                mRouters.remove(i);
            } else {
                final int count = router.mCallbackRecords.size();
                callbackCount += count;
                for (int j = 0; j < count; j++) {
                    MediaRouter.CallbackRecord callback = router.mCallbackRecords.get(j);
                    builder.addSelector(callback.mSelector);
                    boolean callbackRequestingActiveScan =
                            (callback.mFlags & CALLBACK_FLAG_PERFORM_ACTIVE_SCAN) != 0;
                    mActiveScanThrottlingHelper.requestActiveScan(
                            callbackRequestingActiveScan, callback.mTimestamp);
                    if (callbackRequestingActiveScan) {
                        discover = true; // perform active scan implies request discovery
                    }
                    if ((callback.mFlags & CALLBACK_FLAG_REQUEST_DISCOVERY) != 0) {
                        if (!mLowRam) {
                            discover = true;
                        }
                    }
                    if ((callback.mFlags & CALLBACK_FLAG_FORCE_DISCOVERY) != 0) {
                        discover = true;
                    }
                }
            }
        }

        boolean activeScan =
                mActiveScanThrottlingHelper
                        .finalizeActiveScanAndScheduleSuppressActiveScanRunnable();

        mCallbackCount = callbackCount;
        MediaRouteSelector selector = discover ? builder.build() : MediaRouteSelector.EMPTY;

        // MediaRoute2Provider should keep registering discovery preference
        // even when the callback flag is zero.
        updateMr2ProviderDiscoveryRequest(builder.build(), activeScan);

        // Create a new discovery request.
        if (mDiscoveryRequest != null
                && mDiscoveryRequest.getSelector().equals(selector)
                && mDiscoveryRequest.isActiveScan() == activeScan) {
            return; // no change
        }
        if (selector.isEmpty() && !activeScan) {
            // Discovery is not needed.
            if (mDiscoveryRequest == null) {
                return; // no change
            }
            mDiscoveryRequest = null;
        } else {
            // Discovery is needed.
            mDiscoveryRequest = new MediaRouteDiscoveryRequest(selector, activeScan);
        }
        if (DEBUG) {
            Log.d(TAG, "Updated discovery request: " + mDiscoveryRequest);
        }
        if (discover && !activeScan && mLowRam) {
            Log.i(
                    TAG,
                    "Forcing passive route discovery on a low-RAM device, "
                            + "system performance may be affected.  Please consider using "
                            + "CALLBACK_FLAG_REQUEST_DISCOVERY instead of "
                            + "CALLBACK_FLAG_FORCE_DISCOVERY.");
        }

        // Notify providers.
        for (MediaRouter.ProviderInfo providerInfo : mProviders) {
            MediaRouteProvider provider = providerInfo.mProviderInstance;
            if (provider == mMr2Provider) {
                // MediaRoute2Provider is handled by updateMr2ProviderDiscoveryRequest().
                continue;
            }
            provider.setDiscoveryRequest(mDiscoveryRequest);
        }
    }

    private void updateMr2ProviderDiscoveryRequest(
            @NonNull MediaRouteSelector selector, boolean activeScan) {
        if (!isMediaTransferEnabled()) {
            return;
        }

        if (mDiscoveryRequestForMr2Provider != null
                && mDiscoveryRequestForMr2Provider.getSelector().equals(selector)
                && mDiscoveryRequestForMr2Provider.isActiveScan() == activeScan) {
            return; // no change
        }
        if (selector.isEmpty() && !activeScan) {
            // Discovery is not needed.
            if (mDiscoveryRequestForMr2Provider == null) {
                return; // no change
            }
            mDiscoveryRequestForMr2Provider = null;
        } else {
            // Discovery is needed.
            mDiscoveryRequestForMr2Provider = new MediaRouteDiscoveryRequest(selector, activeScan);
        }
        if (DEBUG) {
            Log.d(
                    TAG,
                    "Updated MediaRoute2Provider's discovery request: "
                            + mDiscoveryRequestForMr2Provider);
        }

        mMr2Provider.setDiscoveryRequest(mDiscoveryRequestForMr2Provider);
    }

    /* package */ int getCallbackCount() {
        return mCallbackCount;
    }

    /**
     * Gets whether to enable {@link MediaRoute2Provider}.
     *
     * <p>{@link MediaRoute2Provider} uses the Android platform's {@link android.media.MediaRouter2}
     * in order to connect to {@link MediaRouteProviderService provider services}. Which is in turn
     * necessary for any features that rely on MediaRouter2. Such as Output Switcher, routing
     * controls on wearable devices, and SysUI intelligent device suggestions.
     */
    /* package */ boolean isMediaTransferEnabled() {
        if (mTransferReceiverDeclared) {
            return mRouterParams == null || mRouterParams.isMediaTransferReceiverEnabled();
        } else if (mRouterParams != null
                && mRouterParams.isMediaTransferReceiverEnabledExplicitlySet()) {
            return mRouterParams.isMediaTransferReceiverEnabled();
        } else {
            return false;
        }
    }

    /* package */ boolean isTransferToLocalEnabled() {
        if (mRouterParams == null) {
            return false;
        }
        return mRouterParams.isTransferToLocalEnabled();
    }

    /**  */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    /* package */ boolean isGroupVolumeUxEnabled() {
        return mRouterParams == null
                || mRouterParams.mExtras == null
                || mRouterParams.mExtras.getBoolean(MediaRouterParams.ENABLE_GROUP_VOLUME_UX, true);
    }

    @Override
    public void addProvider(@NonNull MediaRouteProvider providerInstance) {
        addProvider(providerInstance, /* treatRouteDescriptorIdsAsUnique= */ false);
    }

    private void addProvider(
            @NonNull MediaRouteProvider providerInstance, boolean treatRouteDescriptorIdsAsUnique) {
        if (findProviderInfo(providerInstance) == null) {
            // 1. Add the provider to the list.
            MediaRouter.ProviderInfo provider =
                    new MediaRouter.ProviderInfo(providerInstance, treatRouteDescriptorIdsAsUnique);
            mProviders.add(provider);
            if (DEBUG) {
                Log.d(TAG, "Provider added: " + provider);
            }
            mCallbackHandler.post(CallbackHandler.MSG_PROVIDER_ADDED, provider);
            // 2. Create the provider's contents.
            updateProviderContents(provider, providerInstance.getDescriptor());
            // 3. Register the provider callback.
            providerInstance.setCallback(mProviderCallback);
            // 4. Set the discovery request.
            providerInstance.setDiscoveryRequest(mDiscoveryRequest);
        }
    }

    @Override
    public void removeProvider(@NonNull MediaRouteProvider providerInstance) {
        MediaRouter.ProviderInfo provider = findProviderInfo(providerInstance);
        if (provider != null) {
            // 1. Unregister the provider callback.
            providerInstance.setCallback(null);
            // 2. Clear the discovery request.
            providerInstance.setDiscoveryRequest(null);
            // 3. Delete the provider's contents.
            updateProviderContents(provider, null);
            // 4. Remove the provider from the list.
            if (DEBUG) {
                Log.d(TAG, "Provider removed: " + provider);
            }
            mCallbackHandler.post(CallbackHandler.MSG_PROVIDER_REMOVED, provider);
            mProviders.remove(provider);
        }
    }

    @Override
    public void releaseProviderController(
            @NonNull RegisteredMediaRouteProvider provider,
            MediaRouteProvider.@NonNull RouteController controller) {
        if (mSelectedRouteController == controller) {
            selectRoute(
                    chooseFallbackRoute(),
                    UNSELECT_REASON_STOPPED,
                    SelectionInfo.SELECTION_SOURCE_PROVIDER,
                    /* syncMediaRoute1Provider= */ true);
        }
        // TODO: Maybe release a member route controller if the given controller is a member of
        // the selected route.
    }

    /* package */ void updateProviderDescriptor(
            MediaRouteProvider providerInstance, MediaRouteProviderDescriptor descriptor) {
        MediaRouter.ProviderInfo provider = findProviderInfo(providerInstance);
        if (provider != null) {
            // Update the provider's contents.
            updateProviderContents(provider, descriptor);
        }
    }

    private MediaRouter.ProviderInfo findProviderInfo(MediaRouteProvider providerInstance) {
        for (MediaRouter.ProviderInfo providerInfo : mProviders) {
            if (providerInfo.mProviderInstance == providerInstance) {
                return providerInfo;
            }
        }
        return null;
    }

    private void updateProviderContents(
            MediaRouter.ProviderInfo provider, MediaRouteProviderDescriptor providerDescriptor) {
        if (!provider.updateDescriptor(providerDescriptor)) {
            // Nothing to update.
            return;
        }
        // Update all existing routes and reorder them to match
        // the order of their descriptors.
        int targetIndex = 0;
        boolean selectedRouteDescriptorChanged = false;
        if (providerDescriptor != null
                && (providerDescriptor.isValid()
                        || providerDescriptor
                                == mPlatformMediaRouter1RouteProvider.getDescriptor())) {
            final List<MediaRouteDescriptor> routeDescriptors = providerDescriptor.getRoutes();
            // Updating route group's contents requires all member routes' information.
            // Add the groups to the lists and update them later.
            List<Pair<MediaRouter.RouteInfo, MediaRouteDescriptor>> addedGroups = new ArrayList<>();
            List<Pair<MediaRouter.RouteInfo, MediaRouteDescriptor>> updatedGroups =
                    new ArrayList<>();
            for (MediaRouteDescriptor routeDescriptor : routeDescriptors) {
                // PlatformMediaRouter1RouteProvider may have invalid routes
                if (routeDescriptor == null || !routeDescriptor.isValid()) {
                    Log.w(TAG, "Ignoring invalid route descriptor: " + routeDescriptor);
                    continue;
                }
                final String id = routeDescriptor.getId();
                final int sourceIndex = provider.findRouteIndexByDescriptorId(id);

                if (sourceIndex < 0) {
                    // 1. Add the route to the list.
                    String uniqueId = assignRouteUniqueId(provider, id);
                    MediaRouter.RouteInfo route =
                            new MediaRouter.RouteInfo(
                                    provider, id, uniqueId, routeDescriptor.isSystemRoute());

                    provider.mRoutes.add(targetIndex++, route);
                    mRoutes.add(route);
                    // 2. Create the route's contents.
                    if (!routeDescriptor.getGroupMemberIds().isEmpty()) {
                        addedGroups.add(new Pair<>(route, routeDescriptor));
                    } else {
                        route.maybeUpdateDescriptor(routeDescriptor);
                        // 3. Notify clients about addition.
                        if (DEBUG) {
                            Log.d(TAG, "Route added: " + route);
                        }
                        mCallbackHandler.post(CallbackHandler.MSG_ROUTE_ADDED, route);
                    }
                } else if (sourceIndex < targetIndex) {
                    Log.w(TAG, "Ignoring route descriptor with duplicate id: " + routeDescriptor);
                } else {
                    MediaRouter.RouteInfo route = provider.mRoutes.get(sourceIndex);
                    // 1. Reorder the route within the list.
                    Collections.swap(provider.mRoutes, sourceIndex, targetIndex++);
                    // 2. Update the route's contents.
                    if (!routeDescriptor.getGroupMemberIds().isEmpty()) {
                        updatedGroups.add(new Pair<>(route, routeDescriptor));
                    } else {
                        // 3. Notify clients about changes.
                        if (updateRouteDescriptorAndNotify(route, routeDescriptor) != 0) {
                            if (route == mSelectedRoute) {
                                selectedRouteDescriptorChanged = true;
                            }
                        }
                    }
                }
            }
            // Update the new and/or existing groups.
            for (Pair<MediaRouter.RouteInfo, MediaRouteDescriptor> pair : addedGroups) {
                MediaRouter.RouteInfo route = pair.first;
                route.maybeUpdateDescriptor(pair.second);
                if (DEBUG) {
                    Log.d(TAG, "Route added: " + route);
                }
                mCallbackHandler.post(CallbackHandler.MSG_ROUTE_ADDED, route);
            }
            for (Pair<MediaRouter.RouteInfo, MediaRouteDescriptor> pair : updatedGroups) {
                MediaRouter.RouteInfo route = pair.first;
                if (updateRouteDescriptorAndNotify(route, pair.second) != 0) {
                    if (route == mSelectedRoute) {
                        selectedRouteDescriptorChanged = true;
                    }
                }
            }
        } else {
            String message =
                    providerDescriptor != null
                            ? "Ignoring invalid provider descriptor: " + providerDescriptor
                            : "Ignoring null provider descriptor from "
                                    + provider.getComponentName();
            Log.w(TAG, message);
        }

        // Dispose all remaining routes that do not have matching descriptors.
        for (int i = provider.mRoutes.size() - 1; i >= targetIndex; i--) {
            // 1. Delete the route's contents.
            MediaRouter.RouteInfo route = provider.mRoutes.get(i);
            route.maybeUpdateDescriptor(null);
            // 2. Remove the route from the list.
            mRoutes.remove(route);
        }

        // Update the selected route if needed.
        updateSelectedRouteIfNeeded(selectedRouteDescriptorChanged);

        // Now notify clients about routes that were removed.
        // We do this after updating the selected route to ensure
        // that the framework media router observes the new route
        // selection before the removal since removing the currently
        // selected route may have side-effects.
        for (int i = provider.mRoutes.size() - 1; i >= targetIndex; i--) {
            MediaRouter.RouteInfo route = provider.mRoutes.remove(i);
            if (DEBUG) {
                Log.d(TAG, "Route removed: " + route);
            }
            mCallbackHandler.post(CallbackHandler.MSG_ROUTE_REMOVED, route);
        }

        // Notify provider changed.
        if (DEBUG) {
            Log.d(TAG, "Provider changed: " + provider);
        }
        mCallbackHandler.post(CallbackHandler.MSG_PROVIDER_CHANGED, provider);
    }

    /* package */ int updateRouteDescriptorAndNotify(
            MediaRouter.RouteInfo route, MediaRouteDescriptor routeDescriptor) {
        int changes = route.maybeUpdateDescriptor(routeDescriptor);
        if (changes != 0) {
            if ((changes & MediaRouter.RouteInfo.CHANGE_GENERAL) != 0) {
                if (DEBUG) {
                    Log.d(TAG, "Route changed: " + route);
                }
                mCallbackHandler.post(CallbackHandler.MSG_ROUTE_CHANGED, route);
            }
            if ((changes & MediaRouter.RouteInfo.CHANGE_VOLUME) != 0) {
                if (DEBUG) {
                    Log.d(TAG, "Route volume changed: " + route);
                }
                mCallbackHandler.post(CallbackHandler.MSG_ROUTE_VOLUME_CHANGED, route);
            }
            if ((changes & MediaRouter.RouteInfo.CHANGE_PRESENTATION_DISPLAY) != 0) {
                if (DEBUG) {
                    Log.d(TAG, "Route presentation display changed: " + route);
                }
                mCallbackHandler.post(
                        CallbackHandler.MSG_ROUTE_PRESENTATION_DISPLAY_CHANGED, route);
            }
        }
        return changes;
    }

    /* package */ String assignRouteUniqueId(
            MediaRouter.ProviderInfo provider, String routeDescriptorId) {
        // Although route descriptor ids are unique within a provider, it's
        // possible for there to be two providers with the same package name.
        // Therefore we must dedupe the composite id.
        String componentName = provider.getComponentName().flattenToShortString();
        String uniqueId =
                provider.mTreatRouteDescriptorIdsAsUnique
                        ? routeDescriptorId
                        : (componentName + ":" + routeDescriptorId);
        if (provider.mTreatRouteDescriptorIdsAsUnique || findRouteByUniqueId(uniqueId) < 0) {
            mUniqueIdMap.put(new Pair<>(componentName, routeDescriptorId), uniqueId);
            return uniqueId;
        }
        Log.w(
                TAG,
                "Either "
                        + routeDescriptorId
                        + " isn't unique in "
                        + componentName
                        + " or we're trying to assign a unique ID for an already added route");
        int i = 2;
        while (true) {
            String newUniqueId = String.format(Locale.US, "%s_%d", uniqueId, i);
            if (findRouteByUniqueId(newUniqueId) < 0) {
                mUniqueIdMap.put(new Pair<>(componentName, routeDescriptorId), newUniqueId);
                return newUniqueId;
            }
            i++;
        }
    }

    private int findRouteByUniqueId(String uniqueId) {
        final int count = mRoutes.size();
        for (int i = 0; i < count; i++) {
            if (mRoutes.get(i).mUniqueId.equals(uniqueId)) {
                return i;
            }
        }
        return -1;
    }

    /* package */ String getUniqueId(MediaRouter.ProviderInfo provider, String routeDescriptorId) {
        String componentName = provider.getComponentName().flattenToShortString();
        return mUniqueIdMap.get(new Pair<>(componentName, routeDescriptorId));
    }

    /* package */ void updateSelectedRouteIfNeeded(boolean selectedRouteDescriptorChanged) {
        // Update default route.
        if (mDefaultRoute != null && !mDefaultRoute.isSelectable()) {
            Log.i(
                    TAG,
                    "Clearing the default route because it "
                            + "is no longer selectable: "
                            + mDefaultRoute);
            mDefaultRoute = null;
        }
        if (mDefaultRoute == null) {
            for (MediaRouter.RouteInfo route : mRoutes) {
                if (isSystemDefaultRoute(route) && route.isSelectable()) {
                    mDefaultRoute = route;
                    Log.i(TAG, "Found default route: " + mDefaultRoute);
                    break;
                }
            }
        }

        // Update bluetooth route.
        if (mBluetoothRoute != null && !mBluetoothRoute.isSelectable()) {
            Log.i(
                    TAG,
                    "Clearing the bluetooth route because it "
                            + "is no longer selectable: "
                            + mBluetoothRoute);
            mBluetoothRoute = null;
        }
        if (mBluetoothRoute == null) {
            for (MediaRouter.RouteInfo route : mRoutes) {
                if (isSystemLiveAudioOnlyRoute(route) && route.isSelectable()) {
                    mBluetoothRoute = route;
                    Log.i(TAG, "Found bluetooth route: " + mBluetoothRoute);
                    break;
                }
            }
        }

        // Update selected route.
        if (mSelectedRoute == null || !mSelectedRoute.isSelectable()) {
            Log.i(
                    TAG,
                    "Unselecting the current route because it "
                            + "is no longer selectable: "
                            + mSelectedRoute);
            selectRouteInternal(
                    chooseFallbackRoute(),
                    UNSELECT_REASON_DISCONNECTED,
                    SelectionInfo.SELECTION_SOURCE_PROVIDER,
                    /* syncMediaRoute1Provider= */ false);
        } else if (selectedRouteDescriptorChanged) {
            // In case the selected route is a route group, select/unselect route controllers
            // for the added/removed route members.
            maybeUpdateMemberRouteControllers();
            updatePlaybackInfoFromSelectedRoute();
        }
    }

    /* package */ MediaRouter.RouteInfo chooseFallbackRoute() {
        // When the current route is removed or no longer selectable,
        // we want to revert to a live audio route if there is
        // one (usually Bluetooth A2DP).  Failing that, use
        // the default route.
        for (MediaRouter.RouteInfo route : mRoutes) {
            if (route != mDefaultRoute
                    && isSystemLiveAudioOnlyRoute(route)
                    && route.isSelectable()) {
                return route;
            }
        }
        return mDefaultRoute;
    }

    private boolean isSystemLiveAudioOnlyRoute(MediaRouter.RouteInfo route) {
        return route.getProviderInstance() == mPlatformMediaRouter1RouteProvider
                && route.supportsControlCategory(MediaControlIntent.CATEGORY_LIVE_AUDIO)
                && !route.supportsControlCategory(MediaControlIntent.CATEGORY_LIVE_VIDEO);
    }

    private boolean isSystemDefaultRoute(MediaRouter.RouteInfo route) {
        return route.getProviderInstance() == mPlatformMediaRouter1RouteProvider
                && route.mDescriptorId.equals(PlatformMediaRouter1RouteProvider.DEFAULT_ROUTE_ID);
    }

    /* package */ void selectRouteInternal(
            MediaRouter.@NonNull RouteInfo route,
            @MediaRouter.UnselectReason int unselectReason,
            @SelectionInfo.SelectionSource int selectionSource,
            boolean syncMediaRoute1Provider) {
        if (mSelectedRoute == route) {
            return;
        }

        // TODO: b/294968421 - Remove the following logging.
        // We don't call isDefaultRoute or getDefaultRoute as those rely on the global media router
        // being initialized, which is not guaranteed to have happened yet.
        boolean targetIsDefaultRoute = route == mDefaultRoute;
        if (mBluetoothRoute != null && targetIsDefaultRoute) {
            StackTraceElement[] callStack = Thread.currentThread().getStackTrace();
            StringBuilder readableStacktraceBuilder = new StringBuilder();
            readableStacktraceBuilder.append("- Stacktrace: [");
            // callStack[3] is the caller of this method.
            for (int i = 3; i < callStack.length; i++) {
                StackTraceElement caller = callStack[i];
                readableStacktraceBuilder
                        .append(caller.getClassName())
                        .append(".")
                        .append(caller.getMethodName())
                        .append(":")
                        .append(caller.getLineNumber());
                if (i + 1 < callStack.length) {
                    readableStacktraceBuilder.append(", ");
                }
            }
            readableStacktraceBuilder.append("]");
            String selectedRouteString =
                    mSelectedRoute != null
                            ? String.format(
                                    Locale.US,
                                    "%s(BT=%b, syncMediaRoute1Provider=%b)",
                                    mSelectedRoute.getName(),
                                    mSelectedRoute.isBluetooth(),
                                    syncMediaRoute1Provider)
                            : null;
            Log.w(
                    TAG,
                    "Changing selection("
                            + selectedRouteString
                            + ") to default while BT is "
                            + "available: pkgName="
                            + mApplicationContext.getPackageName()
                            + readableStacktraceBuilder);
        }

        // Cancel the previous asynchronous select if exists.
        if (mRequestedRoute != null) {
            mRequestedRoute = null;
            if (mRequestedRouteController != null) {
                mRequestedRouteController.onUnselect(UNSELECT_REASON_ROUTE_CHANGED);
                mRequestedRouteController.onRelease();
                mRequestedRouteController = null;
            }
            mRequestedRouteSource = SelectionInfo.SELECTION_SOURCE_UNKNOWN;
        }

        // TODO: determine how to enable dynamic grouping on pre-R devices.
        if (isMediaTransferEnabled() && route.getProvider().supportsDynamicGroup()) {
            MediaRouteProvider.DynamicGroupRouteController dynamicGroupRouteController =
                    route.getProviderInstance()
                            .onCreateDynamicGroupRouteController(
                                    route.mDescriptorId,
                                    new MediaRouteProvider.RouteControllerOptions.Builder()
                                            .setClientPackageName(
                                                    mApplicationContext.getPackageName())
                                            .build());
            // Select route asynchronously.
            if (dynamicGroupRouteController != null) {
                dynamicGroupRouteController.setOnDynamicRoutesChangedListener(
                        ContextCompat.getMainExecutor(mApplicationContext), mDynamicRoutesListener);
                mRequestedRoute = route;
                mRequestedRouteController = dynamicGroupRouteController;
                mRequestedRouteSource = selectionSource;
                mRequestedRouteController.onSelect();
                return;
            } else {
                Log.w(
                        TAG,
                        "setSelectedRouteInternal: Failed to create dynamic group route "
                                + "controller. route="
                                + route);
            }
        }

        MediaRouteProvider.RouteController routeController =
                route.getProviderInstance()
                        .onCreateRouteController(
                                route.mDescriptorId,
                                new MediaRouteProvider.RouteControllerOptions.Builder()
                                        .setClientPackageName(mApplicationContext.getPackageName())
                                        .build());
        if (routeController != null) {
            routeController.onSelect();
        }

        if (DEBUG) {
            Log.d(TAG, "Route selected: " + route);
        }

        // Don't notify during the initialization.
        if (mSelectedRoute == null) {
            mSelectedRoute = route;
            mSelectedRouteController = routeController;
            SelectionInfo selectionInfo =
                    new SelectionInfo.Builder()
                            .setUnselectReason(unselectReason)
                            .setSelectionSource(selectionSource)
                            .build();
            mCallbackHandler.postRouteSelectedMessage(
                    /* fromRoute= */ null,
                    /* targetRoute= */ route,
                    selectionInfo,
                    syncMediaRoute1Provider);
        } else {
            notifyTransfer(
                    this,
                    route,
                    routeController,
                    unselectReason,
                    selectionSource,
                    syncMediaRoute1Provider,
                    /* requestedRoute= */ null,
                    /* memberRoutes= */ null);
        }
    }

    /* package */ void maybeUpdateMemberRouteControllers() {
        if (!mSelectedRoute.isGroup()) {
            return;
        }
        List<MediaRouter.RouteInfo> routes = mSelectedRoute.getSelectedRoutesInGroup();
        // Build a set of descriptor IDs for the new route group.
        Set<String> idSet = new HashSet<>();
        for (MediaRouter.RouteInfo route : routes) {
            idSet.add(route.mUniqueId);
        }
        // Unselect route controllers for the removed routes.
        Iterator<Map.Entry<String, MediaRouteProvider.RouteController>> iter =
                mRouteControllerMap.entrySet().iterator();
        while (iter.hasNext()) {
            Map.Entry<String, MediaRouteProvider.RouteController> entry = iter.next();
            if (!idSet.contains(entry.getKey())) {
                MediaRouteProvider.RouteController controller = entry.getValue();
                controller.onUnselect(UNSELECT_REASON_UNKNOWN);
                controller.onRelease();
                iter.remove();
            }
        }
        // Select route controllers for the added routes.
        for (MediaRouter.RouteInfo route : routes) {
            if (!mRouteControllerMap.containsKey(route.mUniqueId)) {
                MediaRouteProvider.RouteController controller =
                        route.getProviderInstance()
                                .onCreateRouteController(
                                        route.mDescriptorId, mSelectedRoute.mDescriptorId);
                if (controller != null) {
                    controller.onSelect();
                    mRouteControllerMap.put(route.mUniqueId, controller);
                }
            }
        }
    }

    /* package */ void notifyTransfer(
            GlobalMediaRouter router,
            MediaRouter.RouteInfo route,
            MediaRouteProvider.@Nullable RouteController routeController,
            @MediaRouter.UnselectReason int reason,
            @SelectionInfo.SelectionSource int selectionSource,
            boolean syncMediaRoute1Provider,
            MediaRouter.@Nullable RouteInfo requestedRoute,
            @Nullable
                    Collection<
                            MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor>
                    memberRoutes) {
        if (mTransferNotifier != null) {
            mTransferNotifier.cancel();
            mTransferNotifier = null;
        }
        mTransferNotifier =
                new MediaRouter.PrepareTransferNotifier(
                        router,
                        route,
                        routeController,
                        reason,
                        selectionSource,
                        syncMediaRoute1Provider,
                        requestedRoute,
                        memberRoutes);

        if (mTransferNotifier.mReason != UNSELECT_REASON_ROUTE_CHANGED
                || mOnPrepareTransferListener == null) {
            mTransferNotifier.finishTransfer();
        } else {
            ListenableFuture<Void> future =
                    mOnPrepareTransferListener.onPrepareTransfer(
                            mSelectedRoute, mTransferNotifier.mToRoute);
            if (future == null) {
                mTransferNotifier.finishTransfer();
            } else {
                mTransferNotifier.setFuture(future);
            }
        }
    }

    /* package */ MediaRouteProvider.DynamicGroupRouteController.OnDynamicRoutesChangedListener
            mDynamicRoutesListener =
                    new MediaRouteProvider.DynamicGroupRouteController
                            .OnDynamicRoutesChangedListener() {
                        @Override
                        public void onRoutesChanged(
                                MediaRouteProvider.@NonNull DynamicGroupRouteController controller,
                                @Nullable MediaRouteDescriptor groupRouteDescriptor,
                                @NonNull
                                        Collection<
                                                MediaRouteProvider.DynamicGroupRouteController
                                                        .DynamicRouteDescriptor>
                                        routes) {
                            if (controller == mRequestedRouteController
                                    && groupRouteDescriptor != null) {
                                MediaRouter.ProviderInfo provider = mRequestedRoute.getProvider();
                                String groupId = groupRouteDescriptor.getId();

                                String uniqueId = assignRouteUniqueId(provider, groupId);
                                MediaRouter.GroupRouteInfo route =
                                        new MediaRouter.GroupRouteInfo(provider, groupId, uniqueId);
                                route.maybeUpdateDescriptor(groupRouteDescriptor);

                                if (mSelectedRoute == route) {
                                    return;
                                }

                                notifyTransfer(
                                        GlobalMediaRouter.this,
                                        route,
                                        mRequestedRouteController,
                                        UNSELECT_REASON_ROUTE_CHANGED,
                                        mRequestedRouteSource,
                                        /* syncMediaRoute1Provider= */ true,
                                        mRequestedRoute,
                                        routes);

                                mRequestedRoute = null;
                                mRequestedRouteController = null;
                                mRequestedRouteSource = SelectionInfo.SELECTION_SOURCE_UNKNOWN;
                            } else if (controller == mSelectedRouteController) {
                                if (groupRouteDescriptor != null) {
                                    updateRouteDescriptorAndNotify(
                                            mSelectedRoute, groupRouteDescriptor);
                                }
                                MediaRouter.GroupRouteInfo groupRouteInfo =
                                        mSelectedRoute.asGroup();
                                if (groupRouteInfo != null) {
                                    groupRouteInfo.updateDynamicDescriptors(routes);
                                }
                            }
                        }
                    };

    @Override
    public void onPlatformRouteSelectedByDescriptorId(@NonNull String id) {
        // System route is selected, do not sync the route we selected before.
        mCallbackHandler.removeMessages(CallbackHandler.MSG_ROUTE_SELECTED);
        MediaRouter.ProviderInfo provider = findProviderInfo(mPlatformMediaRouter1RouteProvider);
        if (provider != null) {
            MediaRouter.RouteInfo route = provider.findRouteByDescriptorId(id);
            if (route != null) {
                selectRoute(
                        route,
                        MediaRouter.UNSELECT_REASON_ROUTE_CHANGED,
                        SelectionInfo.SELECTION_SOURCE_SYSTEM,
                        /* syncMediaRoute1Provider= */ false);
            }
        }
    }

    /* package */ void addRemoteControlClient(android.media.RemoteControlClient rcc) {
        int index = findRemoteControlClientRecord(rcc);
        if (index < 0) {
            RemoteControlClientRecord record = new RemoteControlClientRecord(rcc);
            mRemoteControlClients.add(record);
        }
    }

    /* package */ void removeRemoteControlClient(android.media.RemoteControlClient rcc) {
        int index = findRemoteControlClientRecord(rcc);
        if (index >= 0) {
            RemoteControlClientRecord record = mRemoteControlClients.remove(index);
            record.disconnect();
        }
    }

    /* package */ void setMediaSession(Object session) {
        setMediaSessionRecord(session != null ? new MediaSessionRecord(session) : null);
    }

    /* package */ void setMediaSessionCompat(final MediaSessionCompat session) {
        mCompatSession = session;
        setMediaSessionRecord(session != null ? new MediaSessionRecord(session) : null);
    }

    private void setMediaSessionRecord(MediaSessionRecord mediaSessionRecord) {
        if (mMediaSession != null) {
            mMediaSession.clearVolumeHandling();
        }
        mMediaSession = mediaSessionRecord;
        if (mediaSessionRecord != null) {
            updatePlaybackInfoFromSelectedRoute();
        }
    }

    /* package */ MediaSessionCompat.Token getMediaSessionToken() {
        if (mMediaSession != null) {
            return mMediaSession.getToken();
        } else if (mCompatSession != null) {
            return mCompatSession.getSessionToken();
        }
        return null;
    }

    private int findRemoteControlClientRecord(android.media.RemoteControlClient rcc) {
        final int count = mRemoteControlClients.size();
        for (int i = 0; i < count; i++) {
            RemoteControlClientRecord record = mRemoteControlClients.get(i);
            if (record.getRemoteControlClient() == rcc) {
                return i;
            }
        }
        return -1;
    }

    @SuppressLint("NewApi")
    void updatePlaybackInfoFromSelectedRoute() {
        if (mSelectedRoute != null) {
            mPlaybackInfo.volume = mSelectedRoute.getVolume();
            mPlaybackInfo.volumeMax = mSelectedRoute.getVolumeMax();
            mPlaybackInfo.volumeHandling = mSelectedRoute.getVolumeHandling();
            mPlaybackInfo.playbackStream = mSelectedRoute.getPlaybackStream();
            mPlaybackInfo.playbackType = mSelectedRoute.getPlaybackType();
            if (isMediaTransferEnabled() && mSelectedRoute.getProviderInstance() == mMr2Provider) {
                mPlaybackInfo.volumeControlId =
                        MediaRoute2Provider.getSessionIdForRouteController(
                                mSelectedRouteController);
            } else {
                mPlaybackInfo.volumeControlId = null;
            }

            for (RemoteControlClientRecord remoteControlClientRecord : mRemoteControlClients) {
                remoteControlClientRecord.updatePlaybackInfo();
            }
            if (mMediaSession != null) {
                if (mSelectedRoute == getDefaultRoute() || mSelectedRoute == getBluetoothRoute()) {
                    // Local route
                    mMediaSession.clearVolumeHandling();
                } else {
                    @VolumeProviderCompat.ControlType
                    int controlType = VolumeProviderCompat.VOLUME_CONTROL_FIXED;
                    if (mPlaybackInfo.volumeHandling
                            == MediaRouter.RouteInfo.PLAYBACK_VOLUME_VARIABLE) {
                        controlType = VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE;
                    }
                    mMediaSession.configureVolume(
                            controlType,
                            mPlaybackInfo.volumeMax,
                            mPlaybackInfo.volume,
                            mPlaybackInfo.volumeControlId);
                }
            }
        } else {
            if (mMediaSession != null) {
                mMediaSession.clearVolumeHandling();
            }
        }
    }

    @VisibleForTesting
    /* package */ MediaRoute2Provider getMediaRoute2ProviderForTesting() {
        return mMr2Provider;
    }

    private final class ProviderCallback extends MediaRouteProvider.Callback {
        ProviderCallback() {
        }

        @Override
        public void onDescriptorChanged(
                @NonNull MediaRouteProvider provider, MediaRouteProviderDescriptor descriptor) {
            updateProviderDescriptor(provider, descriptor);
        }
    }

    /* package */ final class Mr2ProviderCallback extends MediaRoute2Provider.Callback {
        @Override
        public void onSelectRoute(
                @NonNull String routeDescriptorId,
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource) {
            if (mMr2Provider == null) {
                return;
            }
            MediaRouter.RouteInfo routeToSelect = findMr2RouteByDescriptorId(routeDescriptorId);
            if (routeToSelect == null) {
                // TODO: Address the scheduling gap where MediaRouteProvider#setDescriptor() posts
                // descriptor updates asynchronously while onTransfer() invokes onSelectRoute()
                // synchronously, so this lookup-miss catch-up is not needed.
                updateProviderDescriptor(mMr2Provider, mMr2Provider.getDescriptor());
                routeToSelect = findMr2RouteByDescriptorId(routeDescriptorId);
            }

            if (routeToSelect == null) {
                List<String> mr2RouteIds = new ArrayList<>();
                for (MediaRouter.RouteInfo routeInfo : getRoutes()) {
                    if (routeInfo.getProviderInstance() == mMr2Provider) {
                        mr2RouteIds.add(routeInfo.getDescriptorId());
                    }
                }
                Log.w(
                        TAG,
                        "onSelectRoute: The target RouteInfo is not found for descriptorId="
                                + routeDescriptorId
                                + ". Available ids="
                                + mr2RouteIds);
                return;
            }

            // TODO: b/294968421 - Consider passing a false syncMediaRoute1Provider. This could help
            // with the prevention of setBluetoothA2dpOn(false) bugs, but it could also leave the
            // platform MediaRouter in an inconsistent state. In order to change
            // syncMediaRoute1Provider to false, we need to assess the impact of not calling
            // android.media.MediaRouter.selectRoute as a result of this method call.
            selectRouteInternal(
                    routeToSelect, reason, selectionSource, /* syncMediaRoute1Provider */ true);
        }

        private MediaRouter.@Nullable RouteInfo findMr2RouteByDescriptorId(
                @NonNull String routeDescriptorId) {
            for (MediaRouter.RouteInfo routeInfo : getRoutes()) {
                if (routeInfo.getProviderInstance() != mMr2Provider) {
                    continue;
                }
                if (TextUtils.equals(routeDescriptorId, routeInfo.getDescriptorId())) {
                    return routeInfo;
                }
            }
            return null;
        }

        @Override
        public void onSelectFallbackRoute(
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource) {
            selectRouteToFallbackRoute(reason, selectionSource);
        }

        @Override
        public void onReleaseController(
                MediaRouteProvider.@NonNull RouteController controller,
                @SelectionInfo.SelectionSource int selectionSource) {
            if (controller == mSelectedRouteController) {
                // Stop casting
                selectRouteToFallbackRoute(UNSELECT_REASON_STOPPED, selectionSource);
            } else if (DEBUG) {
                // 'Cast -> Phone' / 'Cast -> Cast(old)' cases triggered by selectRoute().
                // Nothing to do.
                Log.d(
                        TAG,
                        "A RouteController unrelated to the selected route ("
                                + mSelectedRouteController
                                + ") is released."
                                + " controller="
                                + controller);
            }
        }

        /* package */ void selectRouteToFallbackRoute(
                @MediaRouter.UnselectReason int reason,
                @SelectionInfo.SelectionSource int selectionSource) {
            MediaRouter.RouteInfo fallbackRoute = chooseFallbackRoute();
            if (getSelectedRoute() != fallbackRoute) {
                selectRouteInternal(
                        fallbackRoute, reason, selectionSource, /* syncMediaRoute1Provider */ true);
            }
            // Does nothing when the selected route is same with fallback route.
            // This is the difference between this and unselect().
        }
    }

    private final class LocalDeviceSuggestionsImpl implements IDeviceSuggestionsImpl {
        private Map<String, List<SuggestedDeviceInfo>> mSuggestedDevices = Collections.emptyMap();
        private final List<DeviceSuggestionsCallbackRecord> mDeviceSuggestionsCallbackRecords =
                new ArrayList<>();
        private final String mPackageName = mApplicationContext.getPackageName();

        @Override
        public void setDeviceSuggestions(@NonNull List<SuggestedDeviceInfo> suggestedDevices) {
            final List<SuggestedDeviceInfo> immutableDevicesList = List.copyOf(suggestedDevices);
            mSuggestedDevices = Collections.singletonMap(mPackageName, immutableDevicesList);
            for (DeviceSuggestionsCallbackRecord callbackRecord :
                    mDeviceSuggestionsCallbackRecords) {
                Executor executor = callbackRecord.getExecutor();
                executor.execute(
                        () ->
                                callbackRecord
                                        .getDeviceSuggestionsUpdatesCallback()
                                        .onSuggestionsUpdated(mPackageName, immutableDevicesList));
            }
        }

        @Override
        public void clearDeviceSuggestions() {
            mSuggestedDevices = Collections.emptyMap();
            for (DeviceSuggestionsCallbackRecord callbackRecord :
                    mDeviceSuggestionsCallbackRecords) {
                Executor executor = callbackRecord.getExecutor();
                executor.execute(
                        () ->
                                callbackRecord
                                        .getDeviceSuggestionsUpdatesCallback()
                                        .onSuggestionsCleared(mPackageName));
            }
        }

        @Override
        public Map<String, List<SuggestedDeviceInfo>> getDeviceSuggestions() {
            return mSuggestedDevices;
        }

        @Override
        public void registerDeviceSuggestionsUpdatesCallback(
                @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback,
                @NonNull Executor executor) {
            DeviceSuggestionsCallbackRecord callbackRecord =
                    new DeviceSuggestionsCallbackRecord(deviceSuggestionsUpdatesCallback, executor);
            mDeviceSuggestionsCallbackRecords.remove(callbackRecord);
            mDeviceSuggestionsCallbackRecords.add(callbackRecord);
        }

        @Override
        public void unregisterDeviceSuggestionsUpdatesCallback(
                @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback) {
            for (DeviceSuggestionsCallbackRecord callbackRecord :
                    mDeviceSuggestionsCallbackRecords) {
                if (callbackRecord.getDeviceSuggestionsUpdatesCallback()
                        == deviceSuggestionsUpdatesCallback) {
                    mDeviceSuggestionsCallbackRecords.remove(callbackRecord);
                    break;
                }
            }
        }

        private final class DeviceSuggestionsCallbackRecord {
            private final DeviceSuggestionsUpdatesCallback mDeviceSuggestionsUpdatesCallback;
            private final Executor mExecutor;

            DeviceSuggestionsCallbackRecord(
                    @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback,
                    @NonNull Executor executor) {
                mDeviceSuggestionsUpdatesCallback = deviceSuggestionsUpdatesCallback;
                mExecutor = executor;
            }

            public DeviceSuggestionsUpdatesCallback getDeviceSuggestionsUpdatesCallback() {
                return mDeviceSuggestionsUpdatesCallback;
            }

            public Executor getExecutor() {
                return mExecutor;
            }

            @Override
            public boolean equals(@Nullable Object obj) {
                if (this == obj) {
                    return true;
                }
                if (!(obj instanceof DeviceSuggestionsCallbackRecord)) {
                    return false;
                }
                return ((DeviceSuggestionsCallbackRecord) obj).getDeviceSuggestionsUpdatesCallback()
                        == this.getDeviceSuggestionsUpdatesCallback();
            }

            @Override
            public int hashCode() {
                return Objects.hash(getDeviceSuggestionsUpdatesCallback());
            }
        }
    }

    /* package */ interface IDeviceSuggestionsImpl {
        void setDeviceSuggestions(@NonNull List<SuggestedDeviceInfo> suggestedDevices);

        void clearDeviceSuggestions();

        Map<String, List<SuggestedDeviceInfo>> getDeviceSuggestions();

        void registerDeviceSuggestionsUpdatesCallback(
                @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback,
                @NonNull Executor executor);

        void unregisterDeviceSuggestionsUpdatesCallback(
                @NonNull DeviceSuggestionsUpdatesCallback deviceSuggestionsUpdatesCallback);
    }

    private class RouteConnection
            implements MediaRouteProvider.DynamicGroupRouteController
                    .OnDynamicRoutesChangedListener {
        private static final long ROUTE_CONNECTION_TIMEOUT_MS = 20 * DateUtils.SECOND_IN_MILLIS;

        private final MediaRouter.RouteInfo mRequestedRoute;
        private final MediaRouteProvider.DynamicGroupRouteController mController;
        private final Map<String, MediaRouteProvider.RouteController> mRouteIdToMemberControllerMap;
        private final Handler mHandler;
        private final Runnable mRouteConnectionTimeoutRunnable;
        // Holds the {@link MediaRouter.RouteInfo} of the route that corresponds to the dynamic
        // group created as the result of connecting to {@link mRequestedRoute}. or null if the
        // dynamic group hasn't been created by the provider yet.
        private MediaRouter.@Nullable GroupRouteInfo mGroupRoute;

        /* package */ RouteConnection(
                MediaRouter.RouteInfo requestedRoute,
                MediaRouteProvider.DynamicGroupRouteController controller) {
            mRequestedRoute = requestedRoute;
            mController = controller;
            mRouteIdToMemberControllerMap = new HashMap<>();
            mHandler = new Handler(Looper.getMainLooper());
            mRouteConnectionTimeoutRunnable = this::routeConnectionTimeout;
        }

        /* package */ void connect() {
            mController.setOnDynamicRoutesChangedListener(
                    ContextCompat.getMainExecutor(mApplicationContext), this);
            mController.onSelect();
            scheduleRouteConnectionTimeoutRunnable();
        }

        /* package */ void disconnect() {
            for (MediaRouteProvider.RouteController memberController :
                    mRouteIdToMemberControllerMap.values()) {
                memberController.onUnselect(UNSELECT_REASON_DISCONNECTED);
                memberController.onRelease();
            }
            mRouteIdToMemberControllerMap.clear();

            mController.onUnselect(UNSELECT_REASON_DISCONNECTED);
            mController.onRelease();
            notifyRouteDisconnected(MediaRouter.REASON_DISCONNECT_CALLED);
        }

        @Override
        public void onRoutesChanged(
                MediaRouteProvider.@NonNull DynamicGroupRouteController controller,
                @Nullable MediaRouteDescriptor groupRouteDescriptor,
                @NonNull
                        Collection<
                                        MediaRouteProvider.DynamicGroupRouteController
                                                .DynamicRouteDescriptor>
                                routes) {
            if (mController != controller) {
                return;
            }
            MediaRouteDescriptor updatedGroupRouteDescriptor =
                    updateGroupMemberIdsIfNeeded(groupRouteDescriptor, routes);
            if (updatedGroupRouteDescriptor == null && mGroupRoute == null) {
                // The provider has not yet set a group route descriptor, which is needed to
                // establish the connection. We need to wait for a group route descriptor.
                Log.e(
                        TAG,
                        "Failed route connection will null groupRouteDescriptor. Requested route: "
                                + mRequestedRoute);
                return;
            }

            if (mGroupRoute == null) {
                // updatedGroupRouteDescriptor cannot be null.
                mGroupRoute = convertFromRouteDescriptorToRouteInfo(updatedGroupRouteDescriptor);
                mGroupRoute.updateDynamicDescriptors(routes);
                notifyRouteConnected();
            } else {
                // mGroupRoute cannot be null.
                updateRouteDescriptorAndNotify(mGroupRoute, updatedGroupRouteDescriptor);
                mGroupRoute.updateDynamicDescriptors(routes);
            }
            updateMemberRouteControllers();
        }

        private @Nullable MediaRouteDescriptor updateGroupMemberIdsIfNeeded(
                @Nullable MediaRouteDescriptor groupRouteDescriptor,
                @NonNull
                        Collection<
                                        MediaRouteProvider.DynamicGroupRouteController
                                                .DynamicRouteDescriptor>
                                routes) {
            if (groupRouteDescriptor == null) {
                return groupRouteDescriptor;
            }
            boolean memberRoutesMatched =
                    groupRouteDescriptor.getGroupMemberIds().size() == routes.size();
            if (memberRoutesMatched) {
                for (MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor route :
                        routes) {
                    String routeDescriptorId = route.getRouteDescriptor().getId();
                    if (!groupRouteDescriptor.getGroupMemberIds().contains(routeDescriptorId)) {
                        memberRoutesMatched = false;
                        break;
                    }
                }
            }
            if (memberRoutesMatched) {
                return groupRouteDescriptor;
            }
            List<String> groupMemberIds = new ArrayList<>();
            for (MediaRouteProvider.DynamicGroupRouteController.DynamicRouteDescriptor route :
                    routes) {
                groupMemberIds.add(route.getRouteDescriptor().getId());
            }
            return new MediaRouteDescriptor.Builder(groupRouteDescriptor)
                    .clearGroupMemberIds()
                    .addGroupMemberIds(groupMemberIds)
                    .build();
        }

        private void updateMemberRouteControllers() {
            if (mGroupRoute == null) {
                return;
            }
            Set<String> routeIdsToRemove = new HashSet<>(mRouteIdToMemberControllerMap.keySet());
            for (MediaRouter.RouteInfo route : mGroupRoute.mSelectedRoutesInGroup) {
                routeIdsToRemove.remove(route.mUniqueId);
                if (!mRouteIdToMemberControllerMap.containsKey(route.mUniqueId)) {
                    createAndConnectMemberRouteController(route);
                }
            }

            for (String routeId : routeIdsToRemove) {
                disconnectAndRemoveMemberRouteController(routeId);
            }
        }

        private void createAndConnectMemberRouteController(MediaRouter.RouteInfo route) {
            if (mRouteIdToMemberControllerMap.containsKey(route.mUniqueId) || mGroupRoute == null) {
                return;
            }
            MediaRouteProvider.RouteController routeController =
                    mRequestedRoute
                            .getProviderInstance()
                            .onCreateRouteController(
                                    route.getDescriptorId(), mGroupRoute.getDescriptorId());
            if (routeController != null) {
                mRouteIdToMemberControllerMap.put(route.mUniqueId, routeController);
                routeController.onSelect();
            }
        }

        private void disconnectAndRemoveMemberRouteController(String routeId) {
            MediaRouteProvider.RouteController routeController =
                    mRouteIdToMemberControllerMap.get(routeId);
            if (routeController == null) {
                return;
            }
            routeController.onUnselect(UNSELECT_REASON_DISCONNECTED);
            routeController.onRelease();
            mRouteIdToMemberControllerMap.remove(routeId);
        }

        private MediaRouter.GroupRouteInfo convertFromRouteDescriptorToRouteInfo(
                MediaRouteDescriptor routeDescriptor) {
            MediaRouter.ProviderInfo provider = mRequestedRoute.getProvider();
            String descriptorId = routeDescriptor.getId();
            String uniqueId = assignRouteUniqueId(provider, descriptorId);
            MediaRouter.GroupRouteInfo routeInfo =
                    new MediaRouter.GroupRouteInfo(provider, descriptorId, uniqueId);
            routeInfo.maybeUpdateDescriptor(routeDescriptor);
            return routeInfo;
        }

        private void notifyRouteConnected() {
            cancelRouteConnectionTimeoutRunnable();
            mCallbackHandler.postRouteConnectedMessage(
                    mRequestedRoute, Preconditions.checkNotNull(mGroupRoute));
        }

        private void notifyRouteDisconnected(@MediaRouter.DisconnectReason int reason) {
            cancelRouteConnectionTimeoutRunnable();
            mCallbackHandler.postRouteDisconnectedMessage(mRequestedRoute, mGroupRoute, reason);
        }

        private void scheduleRouteConnectionTimeoutRunnable() {
            mHandler.postDelayed(mRouteConnectionTimeoutRunnable, ROUTE_CONNECTION_TIMEOUT_MS);
        }

        private void cancelRouteConnectionTimeoutRunnable() {
            mHandler.removeCallbacks(mRouteConnectionTimeoutRunnable);
        }

        private void routeConnectionTimeout() {
            mController.onUnselect(UNSELECT_REASON_DISCONNECTED);
            mController.onRelease();
            notifyRouteDisconnected(MediaRouter.REASON_ROUTE_CONNECTION_TIMEOUT);
        }
    }

    private final class MediaSessionRecord {
        private final MediaSessionCompat mMsCompat;

        private @VolumeProviderCompat.ControlType int mControlType;
        private int mMaxVolume;
        private VolumeProviderCompat mVpCompat;

        MediaSessionRecord(Object mediaSession) {
            this(MediaSessionCompat.fromMediaSession(mApplicationContext, mediaSession));
        }

        MediaSessionRecord(MediaSessionCompat mediaSessionCompat) {
            mMsCompat = mediaSessionCompat;
        }

        /* package */ void configureVolume(
                @VolumeProviderCompat.ControlType int controlType,
                int max,
                int current,
                @Nullable String volumeControlId) {
            if (mMsCompat != null) {
                if (mVpCompat != null && controlType == mControlType && max == mMaxVolume) {
                    // If we haven't changed control type or max just set the
                    // new current volume
                    mVpCompat.setCurrentVolume(current);
                } else {
                    // Otherwise create a new provider and update
                    mVpCompat =
                            new VolumeProviderCompat(controlType, max, current, volumeControlId) {
                                @Override
                                public void onSetVolumeTo(final int volume) {
                                    mCallbackHandler.post(
                                            () -> {
                                                if (mSelectedRoute != null) {
                                                    mSelectedRoute.requestSetVolume(volume);
                                                }
                                            });
                                }

                                @Override
                                public void onAdjustVolume(final int direction) {
                                    mCallbackHandler.post(
                                            () -> {
                                                if (mSelectedRoute != null) {
                                                    mSelectedRoute.requestUpdateVolume(direction);
                                                }
                                            });
                                }
                            };
                    mMsCompat.setPlaybackToRemote(mVpCompat);
                }
            }
        }

        /* package */ void clearVolumeHandling() {
            if (mMsCompat != null) {
                mMsCompat.setPlaybackToLocal(mPlaybackInfo.playbackStream);
                mVpCompat = null;
            }
        }

        /* package */ MediaSessionCompat.Token getToken() {
            if (mMsCompat != null) {
                return mMsCompat.getSessionToken();
            }
            return null;
        }
    }

    private final class RemoteControlClientRecord
            implements RemoteControlClientCompat.VolumeCallback {
        private final RemoteControlClientCompat mRccCompat;
        private boolean mDisconnected;

        RemoteControlClientRecord(android.media.RemoteControlClient rcc) {
            mRccCompat = RemoteControlClientCompat.obtain(mApplicationContext, rcc);
            mRccCompat.setVolumeCallback(this);
            updatePlaybackInfo();
        }

        /* package */ android.media.RemoteControlClient getRemoteControlClient() {
            return mRccCompat.getRemoteControlClient();
        }

        /* package */ void disconnect() {
            mDisconnected = true;
            mRccCompat.setVolumeCallback(null);
        }

        /* package */ void updatePlaybackInfo() {
            mRccCompat.setPlaybackInfo(mPlaybackInfo);
        }

        @Override
        public void onVolumeSetRequest(int volume) {
            if (!mDisconnected && mSelectedRoute != null) {
                mSelectedRoute.requestSetVolume(volume);
            }
        }

        @Override
        public void onVolumeUpdateRequest(int direction) {
            if (!mDisconnected && mSelectedRoute != null) {
                mSelectedRoute.requestUpdateVolume(direction);
            }
        }
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    /* package */ final class CallbackHandler extends Handler {
        private final ArrayList<MediaRouter.CallbackRecord> mTempCallbackRecords =
                new ArrayList<>();
        private final List<MediaRouter.RouteInfo> mDynamicGroupRoutes = new ArrayList<>();

        private static final int MSG_TYPE_MASK = 0xff00;
        private static final int MSG_TYPE_ROUTE = 0x0100;
        private static final int MSG_TYPE_PROVIDER = 0x0200;
        private static final int MSG_TYPE_ROUTER = 0x0300;

        public static final int MSG_ROUTE_ADDED = MSG_TYPE_ROUTE | 1;
        public static final int MSG_ROUTE_REMOVED = MSG_TYPE_ROUTE | 2;
        public static final int MSG_ROUTE_CHANGED = MSG_TYPE_ROUTE | 3;
        public static final int MSG_ROUTE_VOLUME_CHANGED = MSG_TYPE_ROUTE | 4;
        public static final int MSG_ROUTE_PRESENTATION_DISPLAY_CHANGED = MSG_TYPE_ROUTE | 5;
        public static final int MSG_ROUTE_SELECTED = MSG_TYPE_ROUTE | 6;
        public static final int MSG_ROUTE_UNSELECTED = MSG_TYPE_ROUTE | 7;
        public static final int MSG_ROUTE_ANOTHER_SELECTED = MSG_TYPE_ROUTE | 8;
        public static final int MSG_ROUTE_CONNECTED = MSG_TYPE_ROUTE | 9;
        public static final int MSG_ROUTE_DISCONNECTED = MSG_TYPE_ROUTE | 10;

        public static final int MSG_PROVIDER_ADDED = MSG_TYPE_PROVIDER | 1;
        public static final int MSG_PROVIDER_REMOVED = MSG_TYPE_PROVIDER | 2;
        public static final int MSG_PROVIDER_CHANGED = MSG_TYPE_PROVIDER | 3;

        public static final int MSG_ROUTER_PARAMS_CHANGED = MSG_TYPE_ROUTER | 1;

        /* package */ void postRouteSelectedMessage(
                MediaRouter.@Nullable RouteInfo fromRoute,
                MediaRouter.@NonNull RouteInfo targetRoute,
                @NonNull SelectionInfo selectionInfo,
                boolean syncMediaRoute1Provider) {
            RouteSelectedMessageParams params =
                    new RouteSelectedMessageParams(
                            fromRoute, targetRoute, selectionInfo, syncMediaRoute1Provider);
            Message message = obtainMessage(MSG_ROUTE_SELECTED, params);
            message.arg1 = selectionInfo.getUnselectReason();
            message.sendToTarget();
        }

        /* package */ void postAnotherRouteSelectedMessage(
                MediaRouter.@Nullable RouteInfo requestedRoute,
                MediaRouter.@NonNull RouteInfo targetRoute,
                @NonNull SelectionInfo selectionInfo,
                boolean syncMediaRoute1Provider) {
            RouteSelectedMessageParams params =
                    new RouteSelectedMessageParams(
                            requestedRoute, targetRoute, selectionInfo, syncMediaRoute1Provider);
            Message message = obtainMessage(MSG_ROUTE_ANOTHER_SELECTED, params);
            message.arg1 = selectionInfo.getUnselectReason();
            message.sendToTarget();
        }

        /* package */ void postRouteConnectedMessage(
                MediaRouter.@NonNull RouteInfo requestedRoute,
                MediaRouter.@NonNull RouteInfo connectedRoute) {
            RouteConnectionMessageParams params =
                    new RouteConnectionMessageParams(requestedRoute, connectedRoute);
            Message message = obtainMessage(MSG_ROUTE_CONNECTED, params);
            message.sendToTarget();
        }

        /* package */ void postRouteDisconnectedMessage(
                MediaRouter.@NonNull RouteInfo requestedRoute,
                MediaRouter.@Nullable RouteInfo disconnectedRoute,
                @MediaRouter.DisconnectReason int reason) {
            RouteConnectionMessageParams params =
                    new RouteConnectionMessageParams(requestedRoute, disconnectedRoute);
            Message message = obtainMessage(MSG_ROUTE_DISCONNECTED, params);
            message.arg1 = reason;
            message.sendToTarget();
        }

        /* package */ void post(int msg, Object obj) {
            obtainMessage(msg, obj).sendToTarget();
        }

        /* package */ void post(int msg, Object obj, int arg) {
            Message message = obtainMessage(msg, obj);
            message.arg1 = arg;
            message.sendToTarget();
        }

        @Override
        public void handleMessage(Message msg) {
            final int what = msg.what;
            final Object obj = msg.obj;
            final int arg = msg.arg1;

            if (what == MSG_ROUTE_CHANGED
                    && getSelectedRoute().getId().equals(((MediaRouter.RouteInfo) obj).getId())) {
                updateSelectedRouteIfNeeded(true);
            }

            // Synchronize state with the platform media router.
            syncWithPlatformMediaRouter1RouteProvider(what, obj);

            // Invoke all registered callbacks.
            // Build a list of callbacks before invoking them in case callbacks
            // are added or removed during dispatch.
            try {
                for (int i = mRouters.size(); --i >= 0; ) {
                    MediaRouter router = mRouters.get(i).get();
                    if (router == null) {
                        mRouters.remove(i);
                    } else {
                        mTempCallbackRecords.addAll(router.mCallbackRecords);
                    }
                }

                for (MediaRouter.CallbackRecord tempCallbackRecord : mTempCallbackRecords) {
                    invokeCallback(tempCallbackRecord, what, obj, arg);
                }
            } finally {
                mTempCallbackRecords.clear();
            }
        }

        // Using Pair<RouteInfo, RouteInfo>
        @SuppressWarnings({"unchecked"})
        private void syncWithPlatformMediaRouter1RouteProvider(int what, Object obj) {
            RouteSelectedMessageParams params;
            switch (what) {
                case MSG_ROUTE_ADDED:
                    mPlatformMediaRouter1RouteProvider.onSyncRouteAdded(
                            (MediaRouter.RouteInfo) obj);
                    break;
                case MSG_ROUTE_REMOVED:
                    mPlatformMediaRouter1RouteProvider.onSyncRouteRemoved(
                            (MediaRouter.RouteInfo) obj);
                    break;
                case MSG_ROUTE_CHANGED:
                    mPlatformMediaRouter1RouteProvider.onSyncRouteChanged(
                            (MediaRouter.RouteInfo) obj);
                    break;
                case MSG_ROUTE_SELECTED:
                    params = (RouteSelectedMessageParams) obj;
                    MediaRouter.RouteInfo selectedRoute = params.mTargetRoute;
                    if (params.mSyncMediaRoute1Provider) {
                        mPlatformMediaRouter1RouteProvider.onSyncRouteSelected(selectedRoute);
                    }
                    // TODO(b/166794092): Remove this nullness check
                    if (mDefaultRoute != null && selectedRoute.isDefaultOrBluetooth()) {
                        for (MediaRouter.RouteInfo prevGroupRoute : mDynamicGroupRoutes) {
                            mPlatformMediaRouter1RouteProvider.onSyncRouteRemoved(prevGroupRoute);
                        }
                        mDynamicGroupRoutes.clear();
                    }
                    break;
                case MSG_ROUTE_ANOTHER_SELECTED:
                    params = (RouteSelectedMessageParams) obj;
                    MediaRouter.RouteInfo groupRoute = params.mTargetRoute;
                    mDynamicGroupRoutes.add(groupRoute);
                    mPlatformMediaRouter1RouteProvider.onSyncRouteAdded(groupRoute);
                    if (params.mSyncMediaRoute1Provider) {
                        mPlatformMediaRouter1RouteProvider.onSyncRouteSelected(groupRoute);
                    }
                    break;
            }
        }

        private void invokeCallback(
                MediaRouter.CallbackRecord record, int what, Object obj, int arg) {
            final MediaRouter router = record.mRouter;
            final MediaRouter.Callback callback = record.mCallback;
            switch (what & MSG_TYPE_MASK) {
                case MSG_TYPE_ROUTE:
                    MediaRouter.RouteInfo route;
                    MediaRouter.RouteInfo optionalRoute = null;
                    SelectionInfo selectionInfo = null;
                    if (what == MSG_ROUTE_ANOTHER_SELECTED || what == MSG_ROUTE_SELECTED) {
                        RouteSelectedMessageParams selectedMessageParams =
                                (RouteSelectedMessageParams) obj;
                        route = selectedMessageParams.mTargetRoute;
                        optionalRoute = selectedMessageParams.mFromOrRequestedRoute;
                        selectionInfo = selectedMessageParams.mSelectionInfo;
                    } else if (what == MSG_ROUTE_CONNECTED || what == MSG_ROUTE_DISCONNECTED) {
                        RouteConnectionMessageParams connectionMessageParams =
                                (RouteConnectionMessageParams) obj;
                        route = connectionMessageParams.mRequestedRoute;
                        optionalRoute = connectionMessageParams.mTargetRoute;
                    } else {
                        route = (MediaRouter.RouteInfo) obj;
                    }

                    if (route == null
                            || !record.filterRouteEvent(route, what, optionalRoute, arg)) {
                        break;
                    }
                    switch (what) {
                        case MSG_ROUTE_ADDED:
                            callback.onRouteAdded(router, route);
                            break;
                        case MSG_ROUTE_REMOVED:
                            callback.onRouteRemoved(router, route);
                            break;
                        case MSG_ROUTE_CHANGED:
                            callback.onRouteChanged(router, route);
                            break;
                        case MSG_ROUTE_VOLUME_CHANGED:
                            callback.onRouteVolumeChanged(router, route);
                            break;
                        case MSG_ROUTE_PRESENTATION_DISPLAY_CHANGED:
                            callback.onRoutePresentationDisplayChanged(router, route);
                            break;
                        case MSG_ROUTE_SELECTED:
                            callback.onRouteSelected(router, route, route, selectionInfo);
                            break;
                        case MSG_ROUTE_UNSELECTED:
                            callback.onRouteUnselected(router, route, arg);
                            break;
                        case MSG_ROUTE_ANOTHER_SELECTED:
                            callback.onRouteSelected(router, route, optionalRoute, selectionInfo);
                            break;
                        case MSG_ROUTE_CONNECTED:
                            callback.onRouteConnected(router, optionalRoute, route);
                            break;
                        case MSG_ROUTE_DISCONNECTED:
                            callback.onRouteDisconnected(router, optionalRoute, route, arg);
                            break;
                    }
                    break;
                case MSG_TYPE_PROVIDER:
                    final MediaRouter.ProviderInfo provider = (MediaRouter.ProviderInfo) obj;
                    switch (what) {
                        case MSG_PROVIDER_ADDED:
                            callback.onProviderAdded(router, provider);
                            break;
                        case MSG_PROVIDER_REMOVED:
                            callback.onProviderRemoved(router, provider);
                            break;
                        case MSG_PROVIDER_CHANGED:
                            callback.onProviderChanged(router, provider);
                            break;
                    }
                    break;
                case MSG_TYPE_ROUTER:
                    switch (what) {
                        case MSG_ROUTER_PARAMS_CHANGED:
                            final MediaRouterParams params = (MediaRouterParams) obj;
                            callback.onRouterParamsChanged(router, params);
                            break;
                    }
                    break;
            }
        }
    }

    /**
     * Holds the parameters of {@link CallbackHandler#MSG_ROUTE_SELECTED} and {@link
     * CallbackHandler#MSG_ROUTE_ANOTHER_SELECTED}.
     */
    private static final class RouteSelectedMessageParams {
        /**
         * Holds the origin route for {@link CallbackHandler#MSG_ROUTE_SELECTED}, or the originally
         * requested route for {@link CallbackHandler#MSG_ROUTE_ANOTHER_SELECTED}.
         */
        public final MediaRouter.@Nullable RouteInfo mFromOrRequestedRoute;

        public final MediaRouter.@NonNull RouteInfo mTargetRoute;

        public final boolean mSyncMediaRoute1Provider;

        public final @NonNull SelectionInfo mSelectionInfo;

        private RouteSelectedMessageParams(
                MediaRouter.@Nullable RouteInfo fromOrRequestedRoute,
                MediaRouter.@NonNull RouteInfo targetRoute,
                @NonNull SelectionInfo selectionInfo,
                boolean syncMediaRoute1Provider) {
            mFromOrRequestedRoute = fromOrRequestedRoute;
            mTargetRoute = targetRoute;
            mSelectionInfo = selectionInfo;
            mSyncMediaRoute1Provider = syncMediaRoute1Provider;
        }
    }

    /**
     * Holds the parameters of {@link CallbackHandler#MSG_ROUTE_CONNECTED} and {@link
     * CallbackHandler#MSG_ROUTE_DISCONNECTED}.
     */
    private static final class RouteConnectionMessageParams {
        public final MediaRouter.@NonNull RouteInfo mRequestedRoute;
        public final MediaRouter.@Nullable RouteInfo mTargetRoute;

        private RouteConnectionMessageParams(
                MediaRouter.@NonNull RouteInfo requestedRoute,
                MediaRouter.@Nullable RouteInfo targetRoute) {
            mRequestedRoute = requestedRoute;
            mTargetRoute = targetRoute;
        }
    }
}
