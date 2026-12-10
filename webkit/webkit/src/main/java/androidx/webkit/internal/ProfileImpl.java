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

package androidx.webkit.internal;

import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.ServiceWorkerController;
import android.webkit.WebStorage;

import androidx.annotation.OptIn;
import androidx.annotation.UiThread;
import androidx.webkit.CustomHeader;
import androidx.webkit.HeaderInterceptor;
import androidx.webkit.HeaderInterceptorHandle;
import androidx.webkit.HttpCache;
import androidx.webkit.PrefetchCache;
import androidx.webkit.PrefetchException;
import androidx.webkit.Profile;
import androidx.webkit.RequestMatcher;
import androidx.webkit.SpeculativeLoadingConfig;
import androidx.webkit.SpeculativeLoadingParameters;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewOutcomeReceiver;

import org.chromium.support_lib_boundary.HttpCacheBoundaryInterface;
import org.chromium.support_lib_boundary.OriginMatchedHeaderBoundaryInterface;
import org.chromium.support_lib_boundary.ProfileBoundaryInterface;
import org.chromium.support_lib_boundary.util.BoundaryInterfaceReflectionUtil;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationHandler;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;


/**
 * Internal implementation of Profile.
 */
public class ProfileImpl implements Profile {

    private final @NonNull ProfileBoundaryInterface mProfileImpl;
    private final @NonNull String mName;

    @OptIn(markerClass = ExperimentalUrlPrefetch.class)
    private final PrefetchCache mPrefetchCache;

    // We can't create an instance of a HttpCache in the constructor because it requires certain
    // WebView feature support.
    private @Nullable HttpCache mHttpCache;

    // We need to add equals and hashCode overrides to all new members of the Profile.

    @OptIn(markerClass = ExperimentalUrlPrefetch.class)
    ProfileImpl(@NonNull ProfileBoundaryInterface profileImpl) {
        mProfileImpl = profileImpl;
        mName = profileImpl.getName();
        mPrefetchCache = new PrefetchCache(mName, profileImpl);
    }

    @Override
    public @NonNull String getName() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            return mName;
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull CookieManager getCookieManager() throws IllegalStateException {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.getCookieManager();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull WebStorage getWebStorage() throws IllegalStateException {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.getWebStorage();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    public @NonNull PrefetchCache getPrefetchCache() {
        // Although we can construct a PrefetchCache object without any support from the WebView
        // implementation, all the methods on the PrefetchCache are gated on this feature.
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PREFETCH_CACHE;
        if (!feature.isSupportedByWebView()) {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }

        return mPrefetchCache;
    }

    @Override
    public @NonNull GeolocationPermissions getGeolocationPermissions()
            throws IllegalStateException {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.getGeoLocationPermissions();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull ServiceWorkerController getServiceWorkerController()
            throws IllegalStateException {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.getServiceWorkerController();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    @Deprecated
    public void prefetchUrlAsync(@NonNull String url,
            @Nullable CancellationSignal cancellationSignal, @Nullable Executor callbackExecutor,
            @NonNull SpeculativeLoadingParameters params,
            @NonNull WebViewOutcomeReceiver<@Nullable Void, PrefetchException> outcomeReceiver) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PROFILE_URL_PREFETCH;
        if (feature.isSupportedByWebView()) {
            if (callbackExecutor == null) {
                callbackExecutor = new Handler(Looper.getMainLooper())::post;
            }

            InvocationHandler paramsBoundaryInterface =
                    BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                            new SpeculativeLoadingParametersAdapter(params));

            mProfileImpl.prefetchUrl(url, cancellationSignal, callbackExecutor,
                    paramsBoundaryInterface,
                    PrefetchOperationCallbackAdapter.buildInvocationHandler(outcomeReceiver));

        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    @Deprecated
    public void prefetchUrlAsync(@NonNull String url,
            @Nullable CancellationSignal cancellationSignal, @Nullable Executor callbackExecutor,
            @NonNull WebViewOutcomeReceiver<@Nullable Void, PrefetchException> outcomeReceiver) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PROFILE_URL_PREFETCH;
        if (feature.isSupportedByWebView()) {
            if (callbackExecutor == null) {
                callbackExecutor = new Handler(Looper.getMainLooper())::post;
            }
            mProfileImpl.prefetchUrl(url, cancellationSignal, callbackExecutor,
                    PrefetchOperationCallbackAdapter.buildInvocationHandler(outcomeReceiver));
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    @Deprecated
    @SuppressWarnings({"deprecation", "removal"})
    public void setSpeculativeLoadingConfig(
            @NonNull SpeculativeLoadingConfig speculativeLoadingConfig) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SPECULATIVE_LOADING_CONFIG;
        if (feature.isSupportedByWebView()) {
            InvocationHandler configInvocation =
                    BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                            new SpeculativeLoadingConfigAdapter(speculativeLoadingConfig));
            mProfileImpl.setSpeculativeLoadingConfig(configInvocation);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    public void setMaxPrerenders(int maxPrerenders) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SET_MAX_PRERENDERS;
        if (feature.isSupportedByWebView()) {
            if (maxPrerenders < 1) {
                throw new IllegalArgumentException(
                        "maxPrerenders should be greater than or equal to 1");
            }
            mProfileImpl.setMaxPrerenders(maxPrerenders);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    public void clearMaxPrerenders() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SET_MAX_PRERENDERS;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.clearMaxPrerenders();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Profile.ExperimentalUrlPrefetch
    @Override
    public int getMaxPrerenders() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SET_MAX_PRERENDERS;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.getMaxPrerenders();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }


    @Override
    @ExperimentalWarmUpRendererProcess
    public void warmUpRendererProcess() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.WARM_UP_RENDERER_PROCESS;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.warmUpRendererProcess();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public void addCustomHeader(@NonNull CustomHeader header) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.addOriginMatchedHeader(header.getName(), header.getValue(),
                    header.getRules());
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public boolean hasCustomHeader(@NonNull String headerName) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.hasOriginMatchedHeader(headerName);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull Set<CustomHeader> getCustomHeaders() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            return getCustomHeadersInternal(null, null);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull Set<CustomHeader> getCustomHeaders(@NonNull String name) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            return getCustomHeadersInternal(name, null);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull Set<CustomHeader> getCustomHeaders(@NonNull String name,
            @NonNull String value) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            return getCustomHeadersInternal(name, value);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    private @NonNull Set<CustomHeader> getCustomHeadersInternal(@Nullable String name,
            @Nullable String value) {
        HashSet<CustomHeader> headers = new HashSet<>();
        List<InvocationHandler> originMatchedHeaders =
                mProfileImpl.getOriginMatchedHeaders(name, value);
        for (InvocationHandler handler : originMatchedHeaders) {
            OriginMatchedHeaderBoundaryInterface boundaryObject =
                    BoundaryInterfaceReflectionUtil.castToSuppLibClass(
                            OriginMatchedHeaderBoundaryInterface.class, handler);
            assert boundaryObject != null;
            headers.add(new CustomHeader(boundaryObject.getName(), boundaryObject.getValue(),
                    boundaryObject.getRules()));
        }
        return headers;
    }

    @Override
    public void clearCustomHeader(@NonNull String headerName) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.clearOriginMatchedHeader(headerName, null);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public void clearCustomHeader(@NonNull String headerName, @NonNull String headerValue) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.clearOriginMatchedHeader(headerName, headerValue);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public void clearAllCustomHeaders() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CUSTOM_REQUEST_HEADERS;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.clearAllOriginMatchedHeaders();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    @ExperimentalPreconnect
    public void preconnect(@NonNull String url) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PRECONNECT;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.preconnect(url);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    @ExperimentalPreconnect
    public void enqueuePreconnect(@NonNull String url) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.ENQUEUE_PRECONNECT;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.enqueuePreconnect(url);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    @ExperimentalAddQuicHints
    @Deprecated(forRemoval = true)
    @SuppressWarnings({"deprecation", "removal"})
    public void addQuicHints(@NonNull Set<String> urls) {
        preferQuicFor(urls);
    }

    @Override
    @ExperimentalAddQuicHints
    public void preferQuicFor(@NonNull Set<@NonNull String> urls) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.ADD_QUIC_HINTS_V1;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.addQuicHints(urls);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull HttpCache getHttpCache() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.HTTP_CACHE_MANAGER;
        if (!feature.isSupportedByWebView()) {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }

        if (mHttpCache == null) {
            InvocationHandler httpCache = mProfileImpl.getHttpCache();
            mHttpCache = new HttpCache(mName, Objects.requireNonNull(
                    BoundaryInterfaceReflectionUtil.castToSuppLibClass(
                            HttpCacheBoundaryInterface.class, httpCache)));
        }

        return mHttpCache;
    }

    @Override
    public void setCrossOriginIsolatedAllowlist(@NonNull Set<String> allowedOriginRules) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CROSS_ORIGIN_ISOLATED_ALLOWLIST;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.setCrossOriginIsolatedAllowList(allowedOriginRules);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public @NonNull Set<String> getCrossOriginIsolatedAllowlist() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.CROSS_ORIGIN_ISOLATED_ALLOWLIST;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.getCrossOriginIsolatedAllowList();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    @ExperimentalSelectedSiteIsolation
    public void configureIsolatedSites(@NonNull Set<@NonNull String> sites) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PROFILE_SELECTED_SITE_ISOLATION_V1;
        if (feature.isSupportedByWebView()) {
            mProfileImpl.configureIsolatedSites(sites);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    @ExperimentalSelectedSiteIsolation
    public boolean canConfigureIsolatedSites() {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PROFILE_SELECTED_SITE_ISOLATION_V1;
        if (feature.isSupportedByWebView()) {
            return mProfileImpl.canConfigureIsolatedSites();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    @WebViewCompat.ExperimentalHeaderInterceptor
    @UiThread
    public @NonNull HeaderInterceptorHandle addHeaderInterceptor(
            @NonNull RequestMatcher matcher, @NonNull HeaderInterceptor interceptor) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.HEADER_INTERCEPTOR;
        if (feature.isSupportedByWebView()) {
            Runnable removeRunnable = mProfileImpl.addHeaderInterceptor(
                    matcher::serializeToBoundaryLayer, new HeaderInterceptorAdapter(interceptor));
            return new HeaderInterceptorHandle(removeRunnable);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ProfileImpl)) {
            return false;
        }
        ProfileImpl other = (ProfileImpl) obj;
        return this.mName.equals(other.mName);
    }

    @Override
    public int hashCode() {
        return mName.hashCode();
    }


    /**
     * Factory method that returns the Profile associated with the given invocationHandler.
     */
    static @NonNull Profile forInvocationHandler(
            @NonNull InvocationHandler invocationHandler) {
        ProfileBoundaryInterface profile = BoundaryInterfaceReflectionUtil.castToSuppLibClass(
                ProfileBoundaryInterface.class, invocationHandler);
        assert profile != null;
        return new ProfileImpl(profile);
    }

}
