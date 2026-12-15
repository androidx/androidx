/*
 * Copyright 2025 The Android Open Source Project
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

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.AnyThread;
import androidx.annotation.RequiresFeature;
import androidx.annotation.RestrictTo;
import androidx.annotation.UiThread;
import androidx.webkit.internal.ApiFeature;
import androidx.webkit.internal.WebViewFeatureInternal;

import org.chromium.support_lib_boundary.WebViewPageBoundaryInterface;
import org.chromium.support_lib_boundary.util.BoundaryInterfaceReflectionUtil;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationHandler;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * This class serves solely as a key for Page-associated data.
 * The instance itself functions as the key/identifier through {@link Object#equals(Object)} and
 * {@link Object#hashCode()}.
 * <p>
 * In the following circumstances, multiple navigations may result in the same Page:
 * <ul>
 *     <li>Same-document navigations when
 *     {@link WebViewFeature#NAVIGATION_LISTENER_NON_NULL_PAGE_FOR_SAME_DOCUMENT_NAVIGATIONS} is
 *     supported.</li>
 *     <li>Back or forward navigations that result in the user returning to a previously loaded page
 *     when {@link WebSettingsCompat#setBackForwardCacheEnabled} is enabled.</li>
 * </ul>
 */
public final class Page {

    private final @NonNull WebViewPageBoundaryInterface mPageImpl;

    private Page(@NonNull WebViewPageBoundaryInterface pageImpl) {
        mPageImpl = pageImpl;
    }

    /**
     * Factory method that returns the Page associated with the given invocationHandler.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public static @NonNull Page forInvocationHandler(@NonNull InvocationHandler invocationHandler) {
        WebViewPageBoundaryInterface boundaryInterface =
                BoundaryInterfaceReflectionUtil.castToSuppLibClass(
                        WebViewPageBoundaryInterface.class, invocationHandler);
        assert boundaryInterface != null;
        return (Page) Objects.requireNonNull(
                boundaryInterface.getOrCreatePeer(() -> new Page(boundaryInterface)));
    }

    /**
     * Returns the URL associated with this page instance.
     */
    public @NonNull String getUrl() {
        return mPageImpl.getUrl();
    }

    /**
     * Takes a snapshot of the page's state. This allows you to hold a consistent representation
     * of the page at a certain point in time, as the Page object gets updated as the navigation
     * progresses.
     *
     * @return The immutable {@link PageState} object.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#NAVIGATION_LISTENER_NAVIGATION_STATE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @AnyThread
    @RequiresFeature(name = WebViewFeature.NAVIGATION_LISTENER_NAVIGATION_STATE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public @NonNull PageState captureState() {
        ApiFeature.NoFramework feature =
                WebViewFeatureInternal.NAVIGATION_LISTENER_NAVIGATION_STATE;
        if (feature.isSupportedByWebView()) {
            return PageState.forInvocationHandler(mPageImpl.snapshotState());
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Asynchronously retrieves the canonical URL for this page, as declared by the page via a
     * {@code <link rel="canonical">} element.
     *
     * <p>The live DOM is queried at call time: only the first direct
     * {@code <link rel="canonical">} child of {@code <head>} is consulted, relative {@code href}
     * values are resolved to absolute URLs, and HTTP {@code Link} response headers are not used.
     * If the current page URL has a fragment identifier ({@code #...}) and the declared canonical
     * URL does not, the current page's fragment identifier is appended to the returned canonical
     * URL.
     *
     * <p>The {@code callback} is invoked once on {@code executor} with the canonical URL, or
     * {@code null} if the page does not declare a valid HTTP(S) canonical URL, if the page has
     * been destroyed, or if the renderer process is no longer live (for example, crashed or
     * terminated). If this method is called while the page is in the back-forward cache or while
     * the WebView is paused, callback invocation may be deferred until the page is restored or
     * resumed, or invoked with {@code null} if the page is evicted.
     *
     * <p>Because the canonical URL is self-declared by the page's content without ownership
     * verification, a page may specify any arbitrary HTTP(S) URL, including one on a different
     * origin or scheme (for example, pointing to another domain or downgrading HTTPS to HTTP).
     * Callers must not use the returned URL for security decisions, access control, or attributing
     * identity or trust to an origin.
     *
     * @param executor The {@link Executor} on which {@code callback} will be invoked.
     * @param callback The callback that receives the canonical URL, or {@code null} if none is
     *                 available.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#PAGE_GET_CANONICAL_URL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #getCanonicalUrl(Consumer)
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.PAGE_GET_CANONICAL_URL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public void getCanonicalUrl(
            @NonNull Executor executor,
            @NonNull Consumer<@Nullable String> callback) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PAGE_GET_CANONICAL_URL;
        if (feature.isSupportedByWebView()) {
            mPageImpl.getCanonicalUrl(
                    Objects.requireNonNull(executor, "executor must not be null"),
                    Objects.requireNonNull(callback, "callback must not be null"));
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Asynchronously retrieves the canonical URL for this page, as declared by the page via a
     * {@code <link rel="canonical">} element.
     *
     * <p>The {@code callback} will be executed on the main thread using
     * {@link Looper#getMainLooper()}. To specify the execution thread, use
     * {@link #getCanonicalUrl(Executor, Consumer)}.
     *
     * @param callback The callback that receives the canonical URL, or {@code null} if none is
     *                 available.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#PAGE_GET_CANONICAL_URL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #getCanonicalUrl(Executor, Consumer)
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.PAGE_GET_CANONICAL_URL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public void getCanonicalUrl(@NonNull Consumer<@Nullable String> callback) {
        getCanonicalUrl(new Handler(Looper.getMainLooper())::post, callback);
    }
}
