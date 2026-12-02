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

import android.media.MediaRoute2Info;
import android.media.MediaRoute2ProviderService;
import android.media.RouteDiscoveryPreference;
import android.media.RoutingSessionInfo;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.annotation.GuardedBy;
import androidx.annotation.RequiresApi;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * A minimal non-AndroidX {@link MediaRoute2ProviderService} that publishes routes without
 * AndroidX-specific extras (such as {@link MediaRouter2Utils#KEY_EXTRAS}, {@link
 * MediaRouter2Utils#KEY_DEVICE_TYPE}, or {@link MediaRouter2Utils#KEY_CONTROL_FILTERS}).
 */
@RequiresApi(Build.VERSION_CODES.R)
public class StubNonAndroidXMediaRoute2ProviderService extends MediaRoute2ProviderService {
    public static final String FEATURE_NON_ANDROIDX_TEST =
            "androidx.mediarouter.media.FEATURE_NON_ANDROIDX_TEST";
    public static final String ROUTE_ID = "non_androidx_route_id";
    public static final String ROUTE_NAME = "Non-AndroidX MR2 Route";
    public static final String ROUTE_DESCRIPTION = "Non-AndroidX route description";
    public static final String ROUTE_DEDUP_ID = "non_androidx_dedup_id";
    public static final String ROUTE_ID_2 = "non_androidx_route_id_2";
    public static final String ROUTE_NAME_2 = "Non-AndroidX MR2 Route 2";
    public static final String SESSION_ID = "non_androidx_session_id";
    public static final String SESSION_NAME = "Non-AndroidX MR2 Session";
    public static final String EXTRA_KEY = "non_androidx_extra_key";
    public static final String EXTRA_VALUE = "non_androidx_extra_value";
    public static final int INITIAL_VOLUME = 50;
    public static final int VOLUME_MAX = 100;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private @Nullable RoutingSessionInfo mCurrentSessionInfo;

    @GuardedBy("mLock")
    private boolean mDiscoveryRequested;

    private final List<MediaRoute2Info> mRoutes =
            Collections.unmodifiableList(
                    Arrays.asList(
                            buildRoute(
                                    ROUTE_ID,
                                    ROUTE_NAME,
                                    Collections.singleton(ROUTE_DEDUP_ID)),
                            buildRoute(
                                    ROUTE_ID_2,
                                    ROUTE_NAME_2,
                                    Collections.emptySet())));

    private static MediaRoute2Info buildRoute(
            String routeId, String routeName, Set<String> deduplicationIds) {
        Bundle extras = new Bundle();
        extras.putString(EXTRA_KEY, EXTRA_VALUE);
        MediaRoute2Info.Builder builder =
                new MediaRoute2Info.Builder(routeId, routeName)
                        .addFeature(FEATURE_NON_ANDROIDX_TEST)
                        .setDescription(ROUTE_DESCRIPTION)
                        .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
                        .setVolumeMax(VOLUME_MAX)
                        .setVolume(INITIAL_VOLUME)
                        .setExtras(extras);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Api34Impl.setType(builder, MediaRoute2Info.TYPE_REMOTE_SPEAKER);
            if (!deduplicationIds.isEmpty()) {
                Api34Impl.setDeduplicationIds(builder, deduplicationIds);
            }
        }
        return builder.build();
    }

    @Override
    public void onDiscoveryPreferenceChanged(@NonNull RouteDiscoveryPreference preference) {
        boolean shouldPublish;
        synchronized (mLock) {
            mDiscoveryRequested =
                    preference.getPreferredFeatures().contains(FEATURE_NON_ANDROIDX_TEST);
            shouldPublish = mDiscoveryRequested || mCurrentSessionInfo != null;
        }
        notifyRoutes(shouldPublish ? mRoutes : Collections.emptyList());
    }

    @Override
    public void onCreateSession(
            long requestId,
            @NonNull String packageName,
            @NonNull String routeId,
            @Nullable Bundle sessionHints) {
        RoutingSessionInfo.Builder builder =
                new RoutingSessionInfo.Builder(SESSION_ID, packageName)
                        .addSelectedRoute(routeId)
                        .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
                        .setVolumeMax(VOLUME_MAX)
                        .setVolume(INITIAL_VOLUME);
        if (TextUtils.equals(routeId, ROUTE_ID)) {
            builder.setName(SESSION_NAME).addSelectableRoute(ROUTE_ID_2);
        } else {
            // Leave session name unset for ROUTE_ID_2 to test fallback naming for unnamed
            // single-route and multi-route sessions.
            builder.addSelectableRoute(ROUTE_ID);
        }
        RoutingSessionInfo sessionInfo = builder.build();
        synchronized (mLock) {
            mCurrentSessionInfo = sessionInfo;
        }
        notifySessionCreated(requestId, sessionInfo);
    }

    @Override
    public void onReleaseSession(long requestId, @NonNull String sessionId) {
        boolean shouldClearRoutes;
        synchronized (mLock) {
            if (mCurrentSessionInfo != null
                    && TextUtils.equals(mCurrentSessionInfo.getId(), sessionId)) {
                mCurrentSessionInfo = null;
            }
            shouldClearRoutes = !mDiscoveryRequested && mCurrentSessionInfo == null;
        }
        notifySessionReleased(sessionId);
        if (shouldClearRoutes) {
            notifyRoutes(Collections.emptyList());
        }
    }

    @Override
    public void onSetSessionVolume(long requestId, @NonNull String sessionId, int volume) {
        RoutingSessionInfo updatedSession;
        synchronized (mLock) {
            if (mCurrentSessionInfo == null
                    || !TextUtils.equals(mCurrentSessionInfo.getId(), sessionId)) {
                return;
            }
            updatedSession =
                    new RoutingSessionInfo.Builder(mCurrentSessionInfo).setVolume(volume).build();
            mCurrentSessionInfo = updatedSession;
        }
        notifySessionUpdated(updatedSession);
    }

    @Override
    public void onSetRouteVolume(long requestId, @NonNull String routeId, int volume) {}

    @Override
    public void onSelectRoute(long requestId, @NonNull String sessionId, @NonNull String routeId) {
        RoutingSessionInfo updatedSession;
        synchronized (mLock) {
            if (mCurrentSessionInfo == null
                    || !TextUtils.equals(mCurrentSessionInfo.getId(), sessionId)) {
                return;
            }
            updatedSession =
                    new RoutingSessionInfo.Builder(mCurrentSessionInfo)
                            .addSelectedRoute(routeId)
                            .removeSelectableRoute(routeId)
                            .addDeselectableRoute(routeId)
                            .build();
            mCurrentSessionInfo = updatedSession;
        }
        notifySessionUpdated(updatedSession);
    }

    @Override
    public void onDeselectRoute(
            long requestId, @NonNull String sessionId, @NonNull String routeId) {
        RoutingSessionInfo updatedSession;
        synchronized (mLock) {
            if (mCurrentSessionInfo == null
                    || !TextUtils.equals(mCurrentSessionInfo.getId(), sessionId)) {
                return;
            }
            updatedSession =
                    new RoutingSessionInfo.Builder(mCurrentSessionInfo)
                            .removeSelectedRoute(routeId)
                            .removeDeselectableRoute(routeId)
                            .addSelectableRoute(routeId)
                            .build();
            mCurrentSessionInfo = updatedSession;
        }
        notifySessionUpdated(updatedSession);
    }

    @Override
    public void onTransferToRoute(
            long requestId, @NonNull String sessionId, @NonNull String routeId) {}

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34Impl {
        private Api34Impl() {}

        static void setType(MediaRoute2Info.Builder builder, int type) {
            builder.setType(type);
        }

        static void setDeduplicationIds(
                MediaRoute2Info.Builder builder, Set<String> deduplicationIds) {
            builder.setDeduplicationIds(deduplicationIds);
        }
    }
}
