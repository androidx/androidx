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

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.AnyThread;
import androidx.annotation.CheckResult;
import androidx.annotation.IntDef;
import androidx.annotation.IntRange;
import androidx.annotation.Px;
import androidx.annotation.ReplaceWith;
import androidx.annotation.RequiresFeature;
import androidx.annotation.RequiresOptIn;
import androidx.annotation.RestrictTo;
import androidx.annotation.UiThread;
import androidx.annotation.VisibleForTesting;
import androidx.webkit.internal.ApiFeature;
import androidx.webkit.internal.ApiHelperForO;
import androidx.webkit.internal.ApiHelperForOMR1;
import androidx.webkit.internal.ApiHelperForP;
import androidx.webkit.internal.ApiHelperForQ;
import androidx.webkit.internal.VariationsIdBuffer;
import androidx.webkit.internal.WebMessageAdapter;
import androidx.webkit.internal.WebMessagePortImpl;
import androidx.webkit.internal.WebViewFeatureInternal;
import androidx.webkit.internal.WebViewGlueCommunicator;
import androidx.webkit.internal.WebViewProviderAdapter;
import androidx.webkit.internal.WebViewProviderFactory;
import androidx.webkit.internal.WebViewRenderProcessClientFrameworkAdapter;
import androidx.webkit.internal.WebViewRenderProcessImpl;

import org.chromium.support_lib_boundary.WebViewProviderBoundaryInterface;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Compatibility version of {@link WebView}
 */
public class WebViewCompat {
    private static final Uri WILDCARD_URI = Uri.parse("*");
    private static final Uri EMPTY_URI = Uri.parse("");

    private static final WeakHashMap<WebView, WebViewProviderAdapter> sProviderAdapterCache =
            new WeakHashMap<>();

    private WebViewCompat() {
    } // Don't allow instances of this class to be constructed.

    /**
     * Callback interface supplied to {@link #postVisualStateCallback} for receiving
     * notifications about the visual state.
     */
    public interface VisualStateCallback {
        /**
         * Invoked when the visual state is ready to be drawn in the next {@link WebView#onDraw}.
         *
         * @param requestId The identifier passed to {@link #postVisualStateCallback} when this
         *                  callback was posted.
         */
        @UiThread
        void onComplete(long requestId);
    }

    /**
     * Injection event for when Document is first created, before the rest of the page loads.
     * See {@link #addJavaScriptOnEvent} for usage.
     */
    public static final int INJECTION_EVENT_DOCUMENT_START =
            WebViewProviderBoundaryInterface.JavaScriptInjectionTime.DOCUMENT_START;

    /**
     * Injection event for when all primary resources have been loaded. Corresponds to
     * DomContentLoaded. See {@link #addJavaScriptOnEvent} for usage.
     */
    public static final int INJECTION_EVENT_DOCUMENT_END =
            WebViewProviderBoundaryInterface.JavaScriptInjectionTime.DOCUMENT_END;

    /** Events on which JavaScript can be injected. */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @IntDef(value = {INJECTION_EVENT_DOCUMENT_START, INJECTION_EVENT_DOCUMENT_END})
    @Retention(RetentionPolicy.SOURCE)
    @Target({ElementType.PARAMETER, ElementType.METHOD})
    public @interface JavaScriptInjectionEvent {
    }

    /**
     * Denotes that the Navigate API surface is experimental.
     * It may change without warning.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    public @interface ExperimentalNavigate {}

    /**
     * Denotes that the {@link WebViewCompat#setGoogleAccountsCallback} API surface is experimental.
     * It may change or be removed without warning.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @interface ExperimentalGoogleAccountsCallback {}

    /**
     * Denotes that the WebView-managed download API surface is experimental. This covers
     * {@link #setDownloadHandler(WebView, DownloadHandler)},
     * {@link #setDownloadHandler(WebView, Executor, DownloadHandler)},
     * {@link #clearDownloadHandler(WebView)}, {@link DownloadHandler}, {@link WebDownload} and
     * {@link DownloadException}.
     * It may change or be removed without warning.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @interface ExperimentalDownloadHandler {}

    /**
     * Denotes that the HeaderInterceptor API surface is experimental. This covers
     * {@link #addHeaderInterceptor(WebView, RequestMatcher, HeaderInterceptor)},
     * {@link Profile#addHeaderInterceptor(RequestMatcher, HeaderInterceptor)},
     * {@link HeaderInterceptor}, {@link HeaderUpdates}, {@link HeaderInterceptorHandle},
     * {@link RequestMatcher}, and {@link WebViewFeature#HEADER_INTERCEPTOR}.
     * It may change or be removed without warning.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    public @interface ExperimentalHeaderInterceptor {}

    /**
     * Denotes that the Variations API (e.g. {@link #addVariationsId(int)}) is experimental.
     *
     * <p>It may change without warning and should not be relied upon for non-experimental purposes.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @interface ExperimentalVariations {}

    /**
     * Denotes that the inset API surface is experimental.
     * It may change or be removed without warning.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @interface ExperimentalInset {}

    /** Top edge of the {@link WebView}. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @ExperimentalInset
    public static final int INSET_TYPE_TOP = WebViewProviderBoundaryInterface.InsetType.TOP;

    /** Edges of the {@link WebView} that an inset can be set for. */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @IntDef(value = {INSET_TYPE_TOP})
    @Retention(RetentionPolicy.SOURCE)
    @Target({ElementType.PARAMETER, ElementType.METHOD})
    @ExperimentalInset
    public @interface InsetType {
    }

    /**
     * This listener receives messages sent on the JavaScript object which was injected by {@link
     * #addWebMessageListener(WebView, String, Set, WebMessageListener)}.
     */
    public interface WebMessageListener {
        /**
         * Receives a message sent by a {@code postMessage()} on the injected JavaScript object.
         *
         * <p> Note that when the frame is {@code file:} or {@code content:} origin, the value of
         * {@code sourceOrigin} is a string {@code "null"}. However we highly recommend to not use
         * {@code file:} or {@code content:} URLs, see {@link WebViewAssetLoader} for serving local
         * content under {@code http:} or {@code https:} domain.
         *
         * @param view         The {@link WebView} containing the frame which sent this message.
         * @param message      The message from JavaScript.
         * @param sourceOrigin The origin of the frame that the message is from.
         * @param isMainFrame  {@code true} If the message is from the main frame.
         * @param replyProxy   Used to reply back to the JavaScript object.
         */
        @UiThread
        void onPostMessage(@NonNull WebView view, @NonNull WebMessageCompat message,
                @NonNull Uri sourceOrigin, boolean isMainFrame,
                @NonNull JavaScriptReplyProxy replyProxy);
    }

    /**
     * Posts a {@link VisualStateCallback}, which will be called when
     * the current state of the WebView is ready to be drawn.
     *
     * <p>Because updates to the DOM are processed asynchronously, updates to the DOM may not
     * immediately be reflected visually by subsequent {@link WebView#onDraw} invocations. The
     * {@link VisualStateCallback} provides a mechanism to notify the caller when the contents
     * of the DOM at the current time are ready to be drawn the next time the {@link WebView} draws.
     *
     * <p>The next draw after the callback completes is guaranteed to reflect all the updates to the
     * DOM up to the point at which the {@link VisualStateCallback} was posted, but it may
     * also contain updates applied after the callback was posted.
     *
     * <p>The state of the DOM covered by this API includes the following:
     * <ul>
     * <li>primitive HTML elements (div, img, span, etc..)</li>
     * <li>images</li>
     * <li>CSS animations</li>
     * <li>WebGL</li>
     * <li>canvas</li>
     * </ul>
     * It does not include the state of:
     * <ul>
     * <li>the video tag</li>
     * </ul>
     *
     * <p>To guarantee that the {@link WebView} will successfully render the first frame
     * after the {@link VisualStateCallback#onComplete} method has been called a set of
     * conditions must be met:
     * <ul>
     * <li>If the {@link WebView}'s visibility is set to {@link View#VISIBLE VISIBLE}
     * then * the {@link WebView} must be attached to the view hierarchy.</li>
     * <li>If the {@link WebView}'s visibility is set to
     * {@link View#INVISIBLE INVISIBLE} then the {@link WebView} must be attached to
     * the view hierarchy and must be made {@link View#VISIBLE VISIBLE} from the
     * {@link VisualStateCallback#onComplete} method.</li>
     * <li>If the {@link WebView}'s visibility is set to {@link View#GONE GONE} then
     * the {@link WebView} must be attached to the view hierarchy and its
     * {@link android.widget.AbsoluteLayout.LayoutParams LayoutParams}'s width and height need to be
     * set to fixed values and must be made {@link View#VISIBLE VISIBLE} from the
     * {@link VisualStateCallback#onComplete} method.</li>
     * </ul>
     *
     * <p>When using this API it is also recommended to enable pre-rasterization if the {@link
     * WebView} is off screen to avoid flickering. See
     * {@link WebSettings#setOffscreenPreRaster} for more details and do consider its
     * caveats.
     *
     * @param webview   The WebView to post to.
     * @param requestId An id that will be returned in the callback to allow callers to match
     *                  requests with callbacks.
     * @param callback  The callback to be invoked.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#VISUAL_STATE_CALLBACK} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.VISUAL_STATE_CALLBACK,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void postVisualStateCallback(@NonNull WebView webview, long requestId,
            final @NonNull VisualStateCallback callback) {
        webview.postVisualStateCallback(requestId, new WebView.VisualStateCallback() {
            @Override
            public void onComplete(long l) {
                callback.onComplete(l);
            }
        });
    }

    /**
     * Starts Safe Browsing initialization.
     * <p>
     * URL loads are not guaranteed to be protected by Safe Browsing until after {@code callback} is
     * invoked with {@code true}. Safe Browsing is not fully supported on all devices. For those
     * devices {@code callback} will receive {@code false}.
     * <p>
     * This should not be called if Safe Browsing has been disabled by manifest tag or {@link
     * WebSettings#setSafeBrowsingEnabled}. This prepares resources used for Safe
     * Browsing.
     * <p>
     * This should be called with the Application Context (and will always use the Application
     * context to do its work regardless).
     *
     * @param context  Application Context.
     * @param callback will be called on the UI thread with {@code true} if initialization is
     *                 successful, {@code false} otherwise.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#START_SAFE_BROWSING} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @deprecated In WebView version 122.0.6174.0 and later, this initialization is done
     * automatically, so there is no need to call this API. If called, this API will invoke
     * the {@code callback} immediately with {@code true}, given that Safe Browsing
     * is enabled and supported on the device.
     */
    @AnyThread
    @Deprecated
    @RequiresFeature(name = WebViewFeature.START_SAFE_BROWSING,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void startSafeBrowsing(@NonNull Context context,
            @Nullable ValueCallback<Boolean> callback) {
        ApiFeature.O_MR1 feature = WebViewFeatureInternal.START_SAFE_BROWSING;
        if (feature.isSupportedByFramework()) {
            ApiHelperForOMR1.startSafeBrowsing(context, callback);
        } else if (feature.isSupportedByWebView()) {
            getFactory().getStatics().initSafeBrowsing(context, callback);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Configures a set of hosts (domain names/IP addresses) that are exempt from SafeBrowsing
     * checks. The set is global for all the WebViews.
     * <p>
     * Each rule should take one of these:
     * <table>
     * <tr><th> Rule </th> <th> Example </th> <th> Matches Subdomain</th> </tr>
     * <tr><td> HOSTNAME </td> <td> example.com </td> <td> Yes </td> </tr>
     * <tr><td> .HOSTNAME </td> <td> .example.com </td> <td> No </td> </tr>
     * <tr><td> IPV4_LITERAL </td> <td> 192.168.1.1 </td> <td> No </td></tr>
     * <tr><td> IPV6_LITERAL_WITH_BRACKETS </td><td>[10:20:30:40:50:60:70:80]</td><td>No</td></tr>
     * </table>
     * <p>
     * All other rules, including wildcards, are invalid.
     * <p>
     * The correct syntax for hosts is defined by <a
     * href="https://tools.ietf.org/html/rfc3986#section-3.2.2">RFC 3986</a>.
     *
     * @param hosts    the set of hosts for which to skip Safe Browsing checks
     * @param callback will be called with {@code true} if hosts are successfully added to the
     *                 allowlist, {@code false} if any hosts are malformed. The callback will be
     *                 run on the UI
     *                 thread
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#SAFE_BROWSING_ALLOWLIST} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @AnyThread
    @RequiresFeature(name = WebViewFeature.SAFE_BROWSING_ALLOWLIST,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setSafeBrowsingAllowlist(@NonNull Set<String> hosts,
            @Nullable ValueCallback<Boolean> callback) {
        ApiFeature.O_MR1 preferredFeature =
                WebViewFeatureInternal.SAFE_BROWSING_ALLOWLIST_PREFERRED_TO_PREFERRED;
        ApiFeature.O_MR1 deprecatedFeature =
                WebViewFeatureInternal.SAFE_BROWSING_ALLOWLIST_PREFERRED_TO_DEPRECATED;
        if (preferredFeature.isSupportedByWebView()) {
            getFactory().getStatics().setSafeBrowsingAllowlist(hosts, callback);
            return;
        }
        List<String> hostsList = new ArrayList<>(hosts);
        if (deprecatedFeature.isSupportedByFramework()) {
            ApiHelperForOMR1.setSafeBrowsingWhitelist(hostsList, callback);
        } else if (deprecatedFeature.isSupportedByWebView()) {
            getFactory().getStatics().setSafeBrowsingWhitelist(hostsList, callback);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Sets the list of hosts (domain names/IP addresses) that are exempt from SafeBrowsing checks.
     * The list is global for all the WebViews.
     * <p>
     * Each rule should take one of these:
     * <table>
     * <tr><th> Rule </th> <th> Example </th> <th> Matches Subdomain</th> </tr>
     * <tr><td> HOSTNAME </td> <td> example.com </td> <td> Yes </td> </tr>
     * <tr><td> .HOSTNAME </td> <td> .example.com </td> <td> No </td> </tr>
     * <tr><td> IPV4_LITERAL </td> <td> 192.168.1.1 </td> <td> No </td></tr>
     * <tr><td> IPV6_LITERAL_WITH_BRACKETS </td><td>[10:20:30:40:50:60:70:80]</td><td>No</td></tr>
     * </table>
     * <p>
     * All other rules, including wildcards, are invalid.
     * <p>
     * The correct syntax for hosts is defined by <a
     * href="https://tools.ietf.org/html/rfc3986#section-3.2.2">RFC 3986</a>.
     *
     * @param hosts    the list of hosts
     * @param callback will be called with {@code true} if hosts are successfully added to the
     *                 allowlist. It will be called with {@code false} if any hosts are malformed
     *                 . The callback
     *                 will be run on the UI thread
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#SAFE_BROWSING_WHITELIST} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @deprecated Please use {@link #setSafeBrowsingAllowlist(Set, ValueCallback)} instead.
     */
    @AnyThread
    @Deprecated
    @ReplaceWith(expression = "setSafeBrowsingAllowlist(new HashSet<>(hosts), callback)",
            imports = {"java.util.HashSet"})
    @RequiresFeature(name = WebViewFeature.SAFE_BROWSING_WHITELIST,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setSafeBrowsingWhitelist(@NonNull List<String> hosts,
            @Nullable ValueCallback<Boolean> callback) {
        setSafeBrowsingAllowlist(new HashSet<>(hosts), callback);
    }

    /**
     * Returns a URL pointing to the privacy policy for Safe Browsing reporting.
     *
     * @return the url pointing to a privacy policy document which can be displayed to users.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#SAFE_BROWSING_PRIVACY_POLICY_URL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @AnyThread
    @RequiresFeature(name = WebViewFeature.SAFE_BROWSING_PRIVACY_POLICY_URL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull Uri getSafeBrowsingPrivacyPolicyUrl() {
        ApiFeature.O_MR1 feature =
                WebViewFeatureInternal.SAFE_BROWSING_PRIVACY_POLICY_URL;
        if (feature.isSupportedByFramework()) {
            return ApiHelperForOMR1.getSafeBrowsingPrivacyPolicyUrl();
        } else if (feature.isSupportedByWebView()) {
            return getFactory().getStatics().getSafeBrowsingPrivacyPolicyUrl();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * If WebView has already been loaded into the current process this method will return the
     * package that was used to load it. Otherwise, the package that would be used if the WebView
     * was loaded right now will be returned; this does not cause WebView to be loaded, so this
     * information may become outdated at any time.
     * The WebView package changes either when the current WebView package is updated, disabled, or
     * uninstalled. It can also be changed through a Developer Setting.
     * If the WebView package changes, any app process that has loaded WebView will be killed. The
     * next time the app starts and loads WebView it will use the new WebView package instead.
     *
     * @return the current WebView package, or {@code null} if there is none.
     */
    // Note that this API is not protected by a {@link androidx.webkit.WebViewFeature} since
    // this feature is not dependent on the WebView APK.
    @AnyThread
    public static @Nullable PackageInfo getCurrentWebViewPackage(@NonNull Context context) {
        PackageInfo info = getCurrentLoadedWebViewPackage();
        if (info != null) return info;

        // If WebViewFactory.getLoadedPackageInfo() returns null then WebView hasn't been loaded
        // yet, in that case we need to fetch the name of the WebView package, and fetch the
        // corresponding PackageInfo through the PackageManager
        return getNotYetLoadedWebViewPackageInfo(context);
    }

    /**
     * @return the loaded WebView package, or null if no WebView is created.
     * @see #getCurrentWebViewPackage(Context)
     */
    @AnyThread
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public static @Nullable PackageInfo getCurrentLoadedWebViewPackage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return ApiHelperForO.getCurrentWebViewPackage();
        } else { // L-N
            try {
                return getLoadedWebViewPackageInfo();
            } catch (ClassNotFoundException | IllegalAccessException | InvocationTargetException
                     | NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    /**
     * Return the PackageInfo of the currently loaded WebView APK. This method uses reflection and
     * propagates any exceptions thrown, to the caller.
     */
    // Reflection has been approved by the Jetpack working group.
    @SuppressLint({"PrivateApi", "BanUncheckedReflection"})
    private static PackageInfo getLoadedWebViewPackageInfo()
            throws ClassNotFoundException, NoSuchMethodException, InvocationTargetException,
            IllegalAccessException {
        Class<?> webViewFactoryClass = Class.forName("android.webkit.WebViewFactory");
        return (PackageInfo) webViewFactoryClass.getMethod(
                "getLoadedPackageInfo").invoke(null);
    }

    /**
     * Return the PackageInfo of the WebView APK that would have been used as WebView implementation
     * if WebView was to be loaded right now.
     */
    @SuppressLint({"PrivateApi", "BanUncheckedReflection"})
    @SuppressWarnings("deprecation")
    private static PackageInfo getNotYetLoadedWebViewPackageInfo(Context context) {
        String webviewPackageName;
        try {
            Class<?> webviewUpdateServiceClass =
                    Class.forName("android.webkit.WebViewUpdateService");
            webviewPackageName = (String) webviewUpdateServiceClass.getMethod(
                    "getCurrentWebViewPackageName").invoke(null);
        } catch (ClassNotFoundException | IllegalAccessException | InvocationTargetException
                 | NoSuchMethodException e) {
            return null;
        }
        if (webviewPackageName == null) return null;
        PackageManager pm = context.getPackageManager();
        try {
            return pm.getPackageInfo(webviewPackageName, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private static WebViewProviderAdapter getProvider(WebView webview) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PROVIDER_WEAKLY_REF_WEBVIEW;
        if (feature.isSupportedByWebView()) {
            WebViewProviderAdapter adapter = sProviderAdapterCache.get(webview);
            if (adapter == null) {
                adapter = new WebViewProviderAdapter(createProvider(webview));
                sProviderAdapterCache.put(webview, adapter);
            }
            return adapter;
        }
        return new WebViewProviderAdapter(createProvider(webview));
    }

    /**
     * Creates a message channel to communicate with JS and returns the message
     * ports that represent the endpoints of this message channel. The HTML5 message
     * channel functionality is described
     * <a href="https://html.spec.whatwg.org/multipage/comms.html#messagechannel">here
     * </a>
     *
     * <p>The returned message channels are entangled and already in started state.
     *
     * @return an array of size two, containing the two message ports that form the message channel.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#CREATE_WEB_MESSAGE_CHANNEL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.CREATE_WEB_MESSAGE_CHANNEL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static WebMessagePortCompat @NonNull [] createWebMessageChannel(
            @NonNull WebView webview) {
        return WebMessagePortImpl.portsToCompat(webview.createWebMessageChannel());
    }

    /**
     * Post a message to main frame. The embedded application can restrict the
     * messages to a certain target origin. See
     * <a href="https://html.spec.whatwg.org/multipage/comms.html#posting-messages">
     * HTML5 spec</a> for how target origin can be used.
     * <p>
     * A target origin can be set as a wildcard ("*"). However this is not recommended.
     * See the page above for security issues.
     *
     *
     * <p>
     * When posting a {@link WebMessageCompat} with type {@link WebMessageCompat#TYPE_ARRAY_BUFFER},
     * this method should check if {@link WebViewFeature#isFeatureSupported(String)} returns true
     * for {@link WebViewFeature#WEB_MESSAGE_ARRAY_BUFFER}. Example:
     * <pre class="prettyprint">
     * if (message.getType() == WebMessageCompat.TYPE_ARRAY_BUFFER) {
     *     if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER) {
     *         // ArrayBuffer message is supported, send message here.
     *         WebViewCompat.postWebMessage(webview, message, ...);
     *     }
     * }
     * </pre
     *
     * @param webview The WebView to post to.
     * @param message the WebMessage
     * @param targetOrigin the target origin.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#POST_WEB_MESSAGE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.POST_WEB_MESSAGE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void postWebMessage(@NonNull WebView webview, @NonNull WebMessageCompat message,
            @NonNull Uri targetOrigin) {
        // The wildcard ("*") Uri was first supported in WebView 60, see
        // crrev/5ec5b67cbab33cea51b0ee11a286c885c2de4d5d, so on some Android versions using "*"
        // won't work. WebView has always supported using an empty Uri "" as a wildcard - so convert
        // "*" into "" here.
        if (WILDCARD_URI.equals(targetOrigin)) {
            targetOrigin = EMPTY_URI;
        }

        final ApiFeature.M feature = WebViewFeatureInternal.POST_WEB_MESSAGE;
        // Only String type is supported by framework.
        if (message.getType() == WebMessageCompat.TYPE_STRING) {
            webview.postWebMessage(
                    WebMessagePortImpl.compatToFrameworkMessage(message), targetOrigin);
        } else if (feature.isSupportedByWebView()
                && WebMessageAdapter.isMessagePayloadTypeSupportedByWebView(message.getType())) {
            checkThread(webview);
            getProvider(webview).postWebMessage(message, targetOrigin);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds a {@link WebMessageListener} to the {@link WebView} and injects a JavaScript object into
     * each frame that the {@link WebMessageListener} will listen on.
     *
     * <p>
     * The injected JavaScript object will be named {@code jsObjectName} in the global scope. This
     * will inject the JavaScript object in any frame whose origin matches {@code
     * allowedOriginRules} for every navigation after this call, and the JavaScript object will be
     * available immediately when the page begins to load.
     *
     * <p>
     * Each {@code allowedOriginRules} entry must follow the format {@code SCHEME "://" [
     * HOSTNAME_PATTERN [ ":" PORT ] ]}, each part is explained in the below table:
     *
     * <table>
     * <tr><th>Rule</th><th>Description</th><th>Example</th></tr>
     * <p>
     * <tr>
     * <td>http/https with hostname</td>
     * <td>{@code SCHEME} is http or https; {@code HOSTNAME_PATTERN} is a regular hostname; {@code
     * PORT} is optional, when not present, the rule will match port {@code 80} for http and port
     * {@code 443} for https.</td>
     * <td><ul>
     * <li>{@code https://foobar.com:8080} - Matches https:// URL on port 8080, whose normalized
     * host is foobar.com.</li>
     * <li>{@code https://www.example.com} - Matches https:// URL on port 443, whose normalized host
     * is www.example.com.</li>
     * </ul></td>
     * </tr>
     * <p>
     * <tr>
     * <td>http/https with pattern matching</td>
     * <td>{@code SCHEME} is http or https; {@code HOSTNAME_PATTERN} is a sub-domain matching
     * pattern with a leading {@code *.}; {@code PORT} is optional, when not present, the rule will
     * match port {@code 80} for http and port {@code 443} for https.</td>
     *
     * <td><ul>
     * <li>{@code https://*.example.com} - Matches https://calendar.example.com and
     * https://foo.bar.example.com but not https://example.com.</li>
     * <li>{@code https://*.example.com:8080} - Matches https://calendar.example.com:8080</li>
     * </ul></td>
     * </tr>
     * <p>
     * <tr>
     * <td>http/https with IP literal</td>
     * <td>{@code SCHEME} is https or https; {@code HOSTNAME_PATTERN} is IP literal; {@code PORT} is
     * optional, when not present, the rule will match port {@code 80} for http and port {@code 443}
     * for https.</td>
     *
     * <td><ul>
     * <li>{@code https://127.0.0.1} - Matches https:// URL on port 443, whose IPv4 address is
     * 127.0.0.1</li>
     * <li>{@code https://[::1]} or {@code https://[0:0::1]}- Matches any URL to the IPv6 loopback
     * address with port 443.</li>
     * <li>{@code https://[::1]:99} - Matches any https:// URL to the IPv6 loopback on port 99.</li>
     * </ul></td>
     * </tr>
     * <p>
     * <tr>
     * <td>Custom scheme</td>
     * <td>{@code SCHEME} is a custom scheme; {@code HOSTNAME_PATTERN} and {@code PORT} must not be
     * present.</td>
     * <td><ul>
     * <li>{@code my-app-scheme://} - Matches any my-app-scheme:// URL.</li>
     * </ul></td>
     * </tr>
     * <p>
     * <tr><td>{@code *}</td>
     * <td>Wildcard rule, matches any origin.</td>
     * <td><ul><li>{@code *}</li></ul></td>
     * </table>
     *
     * <p>
     * Note that this is a powerful API, as the JavaScript object will be injected when the frame's
     * origin matches any one of the allowed origins. The HTTPS scheme is strongly recommended for
     * security; allowing HTTP origins exposes the injected object to any potential network-based
     * attackers. If a wildcard {@code "*"} is provided, it will inject the JavaScript object to all
     * frames. A wildcard should only be used if the app wants <b>any</b> third party web page to be
     * able to use the injected object. When using a wildcard, the app must treat received messages
     * as untrustworthy and validate any data carefully.
     *
     * <p>
     * This method can be called multiple times to inject multiple JavaScript objects.
     *
     * <p>
     * Let's say the injected JavaScript object is named {@code myObject}. We will have following
     * methods on that object once it is available to use:
     * <pre class="prettyprint">
     * // Web page (in JavaScript)
     * // message needs to be a JavaScript String or ArrayBuffer, MessagePorts is an optional
     * // parameter.
     * myObject.postMessage(message[, MessagePorts])
     * <p>
     * // To receive messages posted from the app side, assign a function to the "onmessage"
     * // property. This function should accept a single "event" argument. "event" has a "data"
     * // property, which is the message String or ArrayBuffer from the app side.
     * myObject.onmessage = function(event) { ... }
     * <p>
     * // To be compatible with DOM EventTarget's addEventListener, it accepts type and listener
     * // parameters, where type can be only "message" type and listener can only be a JavaScript
     * // function for myObject. An event object will be passed to listener with a "data" property,
     * // which is the message String or ArrayBuffer from the app side.
     * myObject.addEventListener(type, listener)
     * <p>
     * // To be compatible with DOM EventTarget's removeEventListener, it accepts type and listener
     * // parameters, where type can be only "message" type and listener can only be a JavaScript
     * // function for myObject.
     * myObject.removeEventListener(type, listener)
     * </pre>
     *
     * <p>
     * We start the communication between JavaScript and the app from the JavaScript side. In order
     * to send message from the app to JavaScript, it needs to post a message from JavaScript first,
     * so the app will have a {@link JavaScriptReplyProxy} object to respond. Example:
     * <pre class="prettyprint">
     * // Web page (in JavaScript)
     * myObject.onmessage = function(event) {
     *   // prints "Got it!" when we receive the app's response.
     *   console.log(event.data);
     * }
     * myObject.postMessage("I'm ready!");
     * </pre>
     * <pre class="prettyprint">
     * // App (in Java)
     * WebMessageListener myListener = new WebMessageListener() {
     *   &#064;Override
     *   public void onPostMessage(WebView view, WebMessageCompat message, Uri sourceOrigin,
     *            boolean isMainFrame, JavaScriptReplyProxy replyProxy) {
     *     // do something about view, message, sourceOrigin and isMainFrame.
     *     replyProxy.postMessage("Got it!");
     *   }
     * };
     * if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
     *   WebViewCompat.addWebMessageListener(webView, "myObject", rules, myListener);
     * }
     * </pre>
     *
     * <p>
     * Suppose the communication is already setup, to send ArrayBuffer from the app to web, it
     * needs to check feature flag({@link WebViewFeature#WEB_MESSAGE_ARRAY_BUFFER}). Here is a
     * example to send file content from app to web:
     * <pre class="prettyprint">
     * // App (in Java)
     * WebMessageListener myListener = new WebMessageListener() {
     *   &#064;Override
     *   public void onPostMessage(WebView view, WebMessageCompat message, Uri sourceOrigin,
     *            boolean isMainFrame, JavaScriptReplyProxy replyProxy) {
     *     // Communication is setup, send file data to web.
     *     if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER)) {
     *       // Suppose readFileData method is to read content from file.
     *       byte[] fileData = readFileData("myFile.dat");
     *       replyProxy.postMessage(fileData);
     *     }
     *   }
     * }
     * </pre>
     * <pre class="prettyprint">
     * // Web page (in JavaScript)
     * myObject.onmessage = function(event) {
     *   if (event.data instanceof ArrayBuffer) {
     *     const data = event.data;  // Received file content from app.
     *     const dataView = new DataView(data);
     *     // Consume file content by using JavaScript DataView to access ArrayBuffer.
     *   }
     * }
     * myObject.postMessage("Setup!");
     * </pre>
     *
     * <p>
     * Suppose the communication is already setup, and feature flag
     * {@link WebViewFeature#WEB_MESSAGE_ARRAY_BUFFER} is check. Here is a example to download
     * image in WebView, and send to app:
     * <pre class="prettyprint">
     * // Web page (in JavaScript)
     * const response = await fetch('example.jpg');
     * if (response.ok) {
     *     const imageData = await response.arrayBuffer();
     *     myObject.postMessage(imageData);
     * }
     * </pre>
     * <pre class="prettyprint">
     * // App (in Java)
     * WebMessageListener myListener = new WebMessageListener() {
     *   &#064;Override
     *   public void onPostMessage(WebView view, WebMessageCompat message, Uri sourceOrigin,
     *            boolean isMainFrame, JavaScriptReplyProxy replyProxy) {
     *     if (message.getType() == WebMessageCompat.TYPE_ARRAY_BUFFER) {
     *       byte[] imageData = message.getArrayBuffer();
     *       // do something like draw image on ImageView.
     *     }
     *   }
     * };
     * </pre>
     *
     * @param webView            The {@link WebView} instance that we are interacting with.
     * @param jsObjectName       The name for the injected JavaScript object for this {@link
     *                           WebMessageListener}.
     * @param allowedOriginRules A set of matching rules for the allowed origins.
     * @param listener           The {@link WebMessageListener WebMessageListener} to handle
     *                           postMessage() calls on the JavaScript object.
     * @throws IllegalArgumentException      If one of the {@code allowedOriginRules} is invalid.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#WEB_MESSAGE_LISTENER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see JavaScriptReplyProxy
     * @see WebMessageListener
     */
    // UI thread not currently enforced, but required
    @UiThread
    @RequiresFeature(name = WebViewFeature.WEB_MESSAGE_LISTENER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void addWebMessageListener(@NonNull WebView webView, @NonNull String jsObjectName,
            @NonNull Set<String> allowedOriginRules, @NonNull WebMessageListener listener) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.WEB_MESSAGE_LISTENER;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).addWebMessageListener(
                    jsObjectName, allowedOriginRules.toArray(new String[0]), listener);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Removes the {@link WebMessageListener WebMessageListener} associated with {@code
     * jsObjectName}.
     *
     * <p>
     * Note that after this call, the injected JavaScript object is still in the JavaScript context,
     * however any message sent after this call won't reach the {@link WebMessageListener
     * WebMessageListener}.
     *
     * @param webview      The WebView object to remove from.
     * @param jsObjectName The JavaScript object's name that was previously passed to {@link
     *                     #addWebMessageListener(WebView, String, Set, WebMessageListener)}.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#WEB_MESSAGE_LISTENER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #addWebMessageListener(WebView, String, Set, WebMessageListener)
     */
    // UI thread not currently enforced, but required
    @UiThread
    @RequiresFeature(name = WebViewFeature.WEB_MESSAGE_LISTENER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void removeWebMessageListener(
            @NonNull WebView webview, @NonNull String jsObjectName) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.WEB_MESSAGE_LISTENER;
        if (feature.isSupportedByWebView()) {
            getProvider(webview).removeWebMessageListener(jsObjectName);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds a JavaScript script to the {@link WebView} which will be executed in any frame whose
     * origin matches {@code allowedOriginRules} when the document begins to load.
     *
     * <p>Note that the script will run before any of the page's JavaScript code and the DOM tree
     * might not be ready at this moment. It will block the loading of the page until it's finished,
     * so should be kept as short as possible.
     *
     * <p>The injected object from {@link #addWebMessageListener(WebView, String, Set,
     * WebMessageListener)} API will be injected first and the script can rely on the injected
     * object to send messages to the app.
     *
     * <p>The script will only run in frames which begin loading after the call returns, therefore
     * it should typically be called before making any {@code loadUrl()}, {@code loadData()} or
     * {@code loadDataWithBaseURL()} call to load the page.
     *
     * <p>This method can be called multiple times to inject multiple scripts. If more than one
     * script matches a frame's origin, they will be executed in the order they were added.
     *
     * <p>See {@link #addWebMessageListener(WebView, String, Set, WebMessageListener)} for the rules
     * of the {@code allowedOriginRules} parameter.
     *
     * <p>This method should only be called if {@link WebViewFeature#isFeatureSupported(String)}
     * returns {@code true} for {@link WebViewFeature#DOCUMENT_START_SCRIPT}.
     *
     * @param webview            The {@link WebView} instance that we are interacting with.
     * @param script             The JavaScript script to be executed.
     * @param allowedOriginRules A set of matching rules for the allowed origins.
     * @return the {@link ScriptHandler}, which is a handle for removing the script.
     * @throws IllegalArgumentException      If one of the {@code allowedOriginRules} is invalid.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#DOCUMENT_START_SCRIPT} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #addWebMessageListener(WebView, String, Set, WebMessageListener)
     * @see ScriptHandler
     */
    // UI thread not currently enforced, but required
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.DOCUMENT_START_SCRIPT,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull ScriptHandler addDocumentStartJavaScript(
            @NonNull WebView webview,
            @NonNull String script,
            @NonNull Set<String> allowedOriginRules) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.DOCUMENT_START_SCRIPT;
        if (feature.isSupportedByWebView()) {
            return getProvider(webview)
                    .addDocumentStartJavaScript(script, allowedOriginRules.toArray(new String[0]));
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Returns a JavaScriptExecutionWorld for the given name.
     *
     * <p>Use {@link JavaScriptExecutionWorld#PAGE_WORLD_NAME} to get the default execution world.
     * Worlds are associated with the {@link WebView} they are created for. Using a world from one
     * WebView with another WebView will throw an exception.
     *
     * <p>This method should only be called if {@link WebViewFeature#isFeatureSupported(String)}
     * returns {@code true} for {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD}.
     *
     * @param webview The WebView object to associate with the world.
     * @param name    The name of the execution world.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull JavaScriptExecutionWorld getExecutionWorld(
            @NonNull WebView webview, @NonNull String name) {
        final ApiFeature.NoFramework feature =
                WebViewFeatureInternal.JS_INJECTION_IN_FRAME_AND_WORLD;
        if (feature.isSupportedByWebView()) {
            getProvider(webview).getExecutionWorld(name);
            return new JavaScriptExecutionWorld(name, webview);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds a JavaScript script to the {@link WebView} which will be executed in any frame whose
     * origin matches {@code allowedOriginRules} at the page lifecycle event specified in the
     * execution world specified.
     *
     * <p>An object injected through the
     * {@link #addWebMessageListener(WebView, String, Set, JavaScriptExecutionWorld,
     * WebMessageListener)} API will be injected first and the script
     * can rely on the injected object to send messages to the app. The script will only be able
     * to call message listeners registered in the same execution world.
     *
     * <p>The script will only run in frames which begin loading after the call returns, therefore
     * it should typically be called before making any {@code loadUrl()}, {@code loadData()} or
     * {@code loadDataWithBaseURL()} call to load the page.
     *
     * <p>This method can be called multiple times to inject multiple scripts. If more than one
     * script matches a frame's origin, they will be executed in the order they were added.
     *
     * <p>See {@link #addWebMessageListener(WebView, String, Set, WebMessageListener)} for the rules
     * of the {@code allowedOriginRules} parameter.
     *
     * <p>This method should only be called if {@link WebViewFeature#isFeatureSupported(String)}
     * returns {@code true} for {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD}.
     *
     * @param webview            The {@link WebView} instance that we are interacting with.
     * @param script             The JavaScript script to be executed.
     * @param injectionEvent     The lifecycle event to inject the script: either
     *                           {@link WebViewCompat#INJECTION_EVENT_DOCUMENT_START} or
     *                           {@link WebViewCompat#INJECTION_EVENT_DOCUMENT_END}
     * @param allowedOriginRules A set of matching rules for the allowed origins.
     * @param world              The execution world to inject the script.
     * @return the {@link ScriptHandler}, which is a handle for removing the script.
     * @throws IllegalArgumentException      If one of the {@code allowedOriginRules} is invalid
     *                                       or if
     *                                       the {@code world} is invalid.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #addWebMessageListener(WebView, String, Set, WebMessageListener)
     * @see ScriptHandler
     */
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull ScriptHandler addJavaScriptOnEvent(
            @NonNull WebView webview,
            @NonNull String script,
            @JavaScriptInjectionEvent int injectionEvent,
            @NonNull Set<String> allowedOriginRules,
            @NonNull JavaScriptExecutionWorld world) {
        final ApiFeature.NoFramework feature =
                WebViewFeatureInternal.JS_INJECTION_IN_FRAME_AND_WORLD;
        if (feature.isSupportedByWebView()) {
            world.checkWebviewRegistration(webview);
            return getProvider(webview)
                    .addJavaScriptOnEvent(
                            script,
                            injectionEvent,
                            allowedOriginRules.toArray(new String[0]),
                            world.getName());
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds a WebMessageListener to the {@link WebView} which will receive messages posted from the
     * specified {@link JavaScriptExecutionWorld}.
     *
     * <p>Note that WebMessageListeners added through this API are keyed on both name and world.
     * {@code jsObjectName} only need to be unique per world. That is, it is possible to add the
     * same {@code jsObjectName} to 2 or more worlds.
     *
     * <p>This method should only be called if {@link WebViewFeature#isFeatureSupported(String)}
     * returns {@code true} for {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD}.
     *
     * @param webView            The {@link WebView} instance that we are interacting with.
     * @param jsObjectName       The name of the JavaScript object to be injected.
     * @param allowedOriginRules A set of matching rules for the allowed origins.
     * @param world              The {@link JavaScriptExecutionWorld} in which to add the listener.
     * @param listener           The listener to receive messages.
     * @throws IllegalArgumentException      If the {@code world} is invalid.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void addWebMessageListener(
            @NonNull WebView webView,
            @NonNull String jsObjectName,
            @NonNull Set<String> allowedOriginRules,
            @NonNull JavaScriptExecutionWorld world,
            @NonNull WebMessageListener listener) {
        final ApiFeature.NoFramework feature =
                WebViewFeatureInternal.JS_INJECTION_IN_FRAME_AND_WORLD;
        if (feature.isSupportedByWebView()) {
            world.checkWebviewRegistration(webView);
            getProvider(webView)
                    .addWebMessageListener(
                            jsObjectName, allowedOriginRules.toArray(new String[0]),
                            world.getName(), listener);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Removes a WebMessageListener from the {@link WebView} in the specified execution world.
     *
     * <p>If there are 2 listeners with the same name but in different worlds, this will only remove
     * the web listener from the world specified. If there is no listener with
     * {@code jsObjectName} in the world, this will be a no-op.
     *
     * <p>This method should only be called if {@link WebViewFeature#isFeatureSupported(String)}
     * returns {@code true} for {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD}.
     *
     * @param webview      The {@link WebView} instance that we are interacting with.
     * @param world        The execution world from which to remove the listener.
     * @param jsObjectName The name of the JavaScript object that was previously added.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#JS_INJECTION_IN_FRAME_AND_WORLD} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void removeWebMessageListener(
            @NonNull WebView webview,
            @NonNull JavaScriptExecutionWorld world,
            @NonNull String jsObjectName) {
        final ApiFeature.NoFramework feature =
                WebViewFeatureInternal.JS_INJECTION_IN_FRAME_AND_WORLD;
        if (feature.isSupportedByWebView()) {
            world.checkWebviewRegistration(webview);
            getProvider(webview).removeWebMessageListener(jsObjectName, world.getName());
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Gets the WebViewClient for the WebView argument.
     *
     * @return the WebViewClient, or a default client if not yet set
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GET_WEB_VIEW_CLIENT} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.GET_WEB_VIEW_CLIENT,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull WebViewClient getWebViewClient(@NonNull WebView webview) {
        final ApiFeature.O feature = WebViewFeatureInternal.GET_WEB_VIEW_CLIENT;
        if (feature.isSupportedByFramework()) {
            return ApiHelperForO.getWebViewClient(webview);
        } else if (feature.isSupportedByWebView()) {
            checkThread(webview);
            return getProvider(webview).getWebViewClient();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Gets the WebChromeClient.
     *
     * @return the WebChromeClient, or {@code null} if not yet set
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GET_WEB_CHROME_CLIENT} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.GET_WEB_CHROME_CLIENT,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @Nullable WebChromeClient getWebChromeClient(@NonNull WebView webview) {
        final ApiFeature.O feature = WebViewFeatureInternal.GET_WEB_CHROME_CLIENT;
        if (feature.isSupportedByFramework()) {
            return ApiHelperForO.getWebChromeClient(webview);
        } else if (feature.isSupportedByWebView()) {
            checkThread(webview);
            return getProvider(webview).getWebChromeClient();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Gets the WebView renderer associated with this WebView.
     *
     * <p>In Android O and above, WebView may run in "multiprocess"
     * mode. In multiprocess mode, rendering of web content is performed by
     * a sandboxed renderer process separate to the application process.
     * This renderer process may be shared with other WebViews in the
     * application, but is not shared with other application processes.
     *
     * <p>If WebView is running in multiprocess mode, this method returns a
     * handle to the renderer process associated with the WebView, which can
     * be used to control the renderer process.
     *
     * @return the {@link WebViewRenderProcess} renderer handle associated
     * with this {@link WebView}, or {@code null} if
     * WebView is not running in multiprocess mode.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GET_WEB_VIEW_RENDERER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.GET_WEB_VIEW_RENDERER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @Nullable WebViewRenderProcess getWebViewRenderProcess(@NonNull WebView webview) {
        final ApiFeature.Q feature = WebViewFeatureInternal.GET_WEB_VIEW_RENDERER;
        if (feature.isSupportedByFramework()) {
            android.webkit.WebViewRenderProcess renderer = ApiHelperForQ.getWebViewRenderProcess(
                    webview);
            return renderer != null ? WebViewRenderProcessImpl.forFrameworkObject(renderer) : null;
        } else if (feature.isSupportedByWebView()) {
            checkThread(webview);
            return getProvider(webview).getWebViewRenderProcess();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Sets the renderer client object associated with this WebView.
     *
     * <p>The renderer client encapsulates callbacks relevant to WebView renderer
     * state. See {@link WebViewRenderProcessClient} for details.
     *
     * <p>Although many WebView instances may share a single underlying renderer, and renderers may
     * live either in the application process, or in a sandboxed process that is isolated from
     * the application process, instances of {@link WebViewRenderProcessClient} are set per-WebView.
     * Callbacks represent renderer events from the perspective of this WebView, and may or may
     * not be correlated with renderer events affecting other WebViews.
     *
     * @param webview                    the {@link WebView} on which to monitor responsiveness.
     * @param executor                   the {@link Executor} that will be used to execute
     *                                   callbacks.
     * @param webViewRenderProcessClient the {@link WebViewRenderProcessClient} to set for
     *                                   callbacks.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    // WebViewRenderProcessClient is a callback class, so it should be last. See
    // https://issuetracker.google.com/issues/139770271.
    @SuppressLint("LambdaLast")
    @UiThread
    @RequiresFeature(name = WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setWebViewRenderProcessClient(
            @NonNull WebView webview,
            /* @CallbackExecutor */ @NonNull Executor executor,
            @NonNull WebViewRenderProcessClient webViewRenderProcessClient) {
        final ApiFeature.Q feature =
                WebViewFeatureInternal.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE;
        if (feature.isSupportedByFramework()) {
            ApiHelperForQ.setWebViewRenderProcessClient(webview, executor,
                    webViewRenderProcessClient);
        } else if (feature.isSupportedByWebView()) {
            checkThread(webview);
            getProvider(webview).setWebViewRenderProcessClient(
                    executor, webViewRenderProcessClient);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Sets the renderer client object associated with this WebView.
     *
     * <p>See
     * {@link WebViewCompat#setWebViewRenderProcessClient(WebView, Executor,
     * WebViewRenderProcessClient)} for
     * details, with the following differences:
     *
     * <p>Callbacks will execute directly on the thread on which this WebView was instantiated.
     *
     * <p>Passing {@code null} for {@code webViewRenderProcessClient} will clear the renderer client
     * object for this WebView.
     *
     * <p>This method should only be called if
     * {@link WebViewFeature#isFeatureSupported(String)}
     * returns {@code true} for {@link WebViewFeature#WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE}.
     *
     * @param webview                    the {@link WebView} on which to monitor responsiveness.
     * @param webViewRenderProcessClient the {@link WebViewRenderProcessClient} to set for
     *                                   callbacks.
     * @throws UnsupportedOperationException if the
     *                                       WebViewFeature#WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE}
     *                                       feature is not supported.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setWebViewRenderProcessClient(
            @NonNull WebView webview,
            @Nullable WebViewRenderProcessClient webViewRenderProcessClient) {
        final ApiFeature.Q feature =
                WebViewFeatureInternal.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE;
        if (feature.isSupportedByFramework()) {
            ApiHelperForQ.setWebViewRenderProcessClient(webview, webViewRenderProcessClient);
        } else if (feature.isSupportedByWebView()) {
            checkThread(webview);
            getProvider(webview).setWebViewRenderProcessClient(null, webViewRenderProcessClient);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Gets the renderer client object associated with this WebView.
     *
     * @return the {@link WebViewRenderProcessClient} object associated with this WebView, if
     * one has been set via
     * {@link #setWebViewRenderProcessClient(WebView, WebViewRenderProcessClient)} or {@code null}
     * otherwise.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(name = WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @Nullable WebViewRenderProcessClient getWebViewRenderProcessClient(
            @NonNull WebView webview) {
        final ApiFeature.Q feature =
                WebViewFeatureInternal.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE;
        if (feature.isSupportedByFramework()) {
            android.webkit.WebViewRenderProcessClient renderer =
                    ApiHelperForQ.getWebViewRenderProcessClient(webview);
            if (renderer == null
                    || !(renderer instanceof WebViewRenderProcessClientFrameworkAdapter)) {
                return null;
            }
            return ((WebViewRenderProcessClientFrameworkAdapter) renderer)
                    .getFrameworkRenderProcessClient();
        } else if (feature.isSupportedByWebView()) {
            checkThread(webview);
            return getProvider(webview).getWebViewRenderProcessClient();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Returns true if {@link WebView} is running in multi process mode.
     *
     * <p>In Android O and above, WebView may run in "multiprocess"
     * mode. In multiprocess mode, rendering of web content is performed by
     * a sandboxed renderer process separate to the application process.
     * This renderer process may be shared with other WebViews in the
     * application, but is not shared with other application processes.
     *
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#MULTI_PROCESS} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @AnyThread
    @RequiresFeature(name = WebViewFeature.MULTI_PROCESS,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static boolean isMultiProcessEnabled() {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROCESS;
        if (feature.isSupportedByWebView()) {
            return getFactory().getStatics().isMultiProcessEnabled();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Gets the WebView variations encoded to be used as the X-Client-Data HTTP header.
     *
     * <p>The app is responsible for adding the X-Client-Data header to any request that may use
     * variations metadata, such as requests to Google web properties. The returned string will be a
     * base64 encoded ClientVariations proto:
     * <a href="https://source.chromium.org/chromium/chromium/src/+/main:components/variations/proto/client_variations.proto">
     * https://source.chromium.org/chromium/chromium/src/+/main:components/variations/proto/client_variations.proto</a>
     *
     * @return the variations header. The string may be empty if the header is not available.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GET_VARIATIONS_HEADER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see WebView#loadUrl(String, Map)
     */
    @AnyThread
    @RequiresFeature(
            name = WebViewFeature.GET_VARIATIONS_HEADER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull String getVariationsHeader() {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.GET_VARIATIONS_HEADER;
        if (feature.isSupportedByWebView()) {
            return getFactory().getStatics().getVariationsHeader();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Sets the Profile with its name as the current Profile for this WebView.
     * <ul>
     * <li> This should be called before doing anything else with WebView other than attaching it to
     * the view hierarchy.
     * <li> This should be only called if WebView is to use a Profile other than the default.
     * <li> This method will create the profile if it doesn't exist.
     * </ul>
     *
     * @param webView     the WebView to modify.
     * @param profileName the name of the profile to use in the passed {@code webView}.
     * @throws IllegalStateException if the WebView has been destroyed.
     * @throws IllegalStateException if the previous profile has been accessed via a call to
     *                               {@link WebViewCompat#getProfile(WebView)}.
     * @throws IllegalStateException if the profile has already been set previously via this method.
     * @throws IllegalStateException if {@link WebView#evaluateJavascript(String, ValueCallback)} is
     *                               called on the WebView before this method.
     * @throws IllegalStateException if the WebView has previously navigated to a web page.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#MULTI_PROFILE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.MULTI_PROFILE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setProfile(@NonNull WebView webView,
            @NonNull String profileName) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).setProfileWithName(profileName);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Gets the Profile associated with this WebView.
     * <p>
     * Gets the profile object set on this WebView using
     * {@link WebViewCompat#setProfile(WebView, String)}, or the default profile if it has not
     * been changed.
     *
     * @param webView the WebView to get the profile object associated with.
     * @return the profile object set to this WebView.
     * @throws IllegalStateException         if the WebView has been destroyed.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#MULTI_PROFILE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @UiThread
    @RequiresFeature(
            name = WebViewFeature.MULTI_PROFILE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static @NonNull Profile getProfile(@NonNull WebView webView) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.MULTI_PROFILE;
        if (feature.isSupportedByWebView()) {
            return getProvider(webView).getProfile();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Returns whether this WebView is muted.
     *
     * @param webView the WebView for which to check mute status.
     * @return true if the WebView is muted, false otherwise.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#MUTE_AUDIO} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    // UI thread not currently enforced, but required
    @UiThread
    @RequiresFeature(name = WebViewFeature.MUTE_AUDIO,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static boolean isAudioMuted(@NonNull WebView webView) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.MUTE_AUDIO;
        if (feature.isSupportedByWebView()) {
            return getProvider(webView).isAudioMuted();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Mute or un-mute this WebView.
     *
     * @param webView the WebView for which to control muting.
     * @param mute    true to mute the WebView; false to un-mute the WebView.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#MUTE_AUDIO} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    // UI thread not currently enforced, but required
    @UiThread
    @RequiresFeature(name = WebViewFeature.MUTE_AUDIO,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setAudioMuted(@NonNull WebView webView, boolean mute) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.MUTE_AUDIO;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).setAudioMuted(mute);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Denotes that the async startup-related API (e.g {@code startupWebView}, {@code
     * ProcessGlobalConfig.setUiThreadStartupMode}) is experimental.
     *
     * <p>It may change without warning and should not be relied upon for non-experimental purposes.
     */
    @Retention(RetentionPolicy.CLASS)
    @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
    @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
    public @interface ExperimentalAsyncStartUp {
    }

    /**
     * Callback interface for
     * {@link WebViewCompat#startUpWebView(Context, WebViewStartUpConfig, WebViewStartUpCallback)}.
     *
     * @deprecated This is set for removal in the next release,
     * use {@link #startUpWebView(Context, WebViewStartUpConfig, WebViewOutcomeReceiver)}
     */
    @Deprecated(forRemoval = true)
    @ExperimentalAsyncStartUp
    public interface WebViewStartUpCallback {
        /**
         * Called when WebView startup completes successfully.
         *
         * @param result The async startup result.
         */
        void onSuccess(@NonNull WebViewStartUpResult result);
    }

    /**
     * Asynchronously trigger WebView startup.
     * <p>
     * WebView startup is a time-consuming process that is normally triggered during the first
     * usage of WebView related APIs. WebView startup happens once per process.
     * For example, the first call to {@code new WebView()} can take longer to
     * complete than future calls due to WebView startup being triggered. The Android
     * UI thread remains blocked till the startup completes.
     * <p>
     * This method allows callers to trigger WebView startup at a time of their choosing.
     * <p>
     * There are performance improvements this API provides.
     * This method ensures that the portions of WebView startup which are able to run in the
     * background will do so. Other portions of startup will still run on the UI thread.
     * <p>
     * Any APIs in {@code android.webkit} and {@code androidx.webkit} (including
     * {@link WebViewFeature}) MUST only be called after the callback is invoked in order to
     * ensure the maximum benefit.
     * There is no feature check or call to {@link WebViewFeature} required for using this method.
     * <p>
     * This API can be called multiple times. The callback will be called promptly if startup
     * has already completed.
     * <p>
     * This is an experimental API and unsuitable for non-experimental use.
     * This method can be removed in future versions of the library.
     *
     * @param context  Application Context.
     * @param config   configuration for startup.
     * @param callback the callback triggered when WebView startup is complete. This will be called
     *                 on the main looper (Looper.getMainLooper()).
     * @deprecated This is an experimental version and is planned to be removed in the next
     * release.
     * Use
     * {@link #startUpWebView(Context, WebViewStartUpConfig, WebViewOutcomeReceiver)} instead.
     */
    @Deprecated(forRemoval = true)
    @ExperimentalAsyncStartUp
    @AnyThread
    public static void startUpWebView(
            @NonNull Context context,
            @NonNull WebViewStartUpConfig config,
            @NonNull WebViewStartUpCallback callback) {
        config.getBackgroundExecutor().execute(() -> {
            // Invoke provider init.
            WebViewGlueCommunicator.getWebViewClassLoader();
            if (WebViewFeatureInternal.ASYNC_WEBVIEW_STARTUP.isSupportedByWebView()) {
                // We want to ensure that the callback is run on the Android main looper. The
                // callee
                // doesn't guarantee this. It's also desirable to post it to make sure that
                // we don't
                // run the app's callback synchronously from inside startChromiumLocked:
                // - This helps avoid making the blocking task longer.
                // - If the app's callback has a problem the stack trace will hopefully make it
                // clearer that it's not WebView's fault since WebView code will not be in the
                // stack trace.
                getFactory().startUpWebView(
                        config,
                        new Handler(Looper.getMainLooper())::post,
                        callback);
                return;
            }
            if (config.shouldRunUiThreadStartUpTasks()) {
                // This method implicitly does WebView startup.
                WebSettings.getDefaultUserAgent(context.getApplicationContext());
            } else {
                // On versions of WebView without the underlying support for the API the only
                // part
                // of startup we can do without blocking the UI thread already happened during
                // `getWebViewClassLoader` above and so there's nothing more to do.
            }
            // Trigger the callback from the main looper.
            // The framework doesn't support providing any diagnostic information, therefore,
            // returning `null` for every method.
            new Handler(Looper.getMainLooper()).post(
                    () -> callback.onSuccess(new NullReturningWebViewStartUpResult()));
        });
    }

    /**
     * Asynchronously trigger WebView startup.
     * <p>
     * WebView startup is a time-consuming process that is normally triggered during the first
     * usage of WebView related APIs. WebView startup happens once per process.
     * For example, the first call to {@code new WebView()} can take longer to
     * complete than future calls due to WebView startup being triggered. The Android
     * UI thread remains blocked till the startup completes.
     * <p>
     * This method allows callers to trigger WebView startup at a time of their choosing.
     * <p>
     * There are performance improvements this API provides.
     * This method ensures that the portions of WebView startup which are able to run in the
     * background will do so. Other portions of startup will still run on the UI thread.
     * <p>
     * Any APIs in {@code android.webkit} and {@code androidx.webkit} (including
     * {@link WebViewFeature}) MUST only be called after the callback is invoked in order to
     * ensure the maximum benefit.
     * There is no feature check or call to {@link WebViewFeature} required for using this method.
     * <p>
     * This API can be called multiple times. The callback will be called promptly if startup
     * has already completed.
     * <p>
     * Startup is not expected to fail under normal circumstances, but can in rare cases. If a
     * failure has been reported to the callback, calling any other WebView APIs is likely to throw
     * an exception or immediately crash, and should be avoided if possible.
     * <p>
     * The callback will be executed on the main thread using {@link Looper#getMainLooper()}. To
     * specify the execution thread for the callback, use
     * {@link #startUpWebView(Context, WebViewStartUpConfig, Executor, WebViewOutcomeReceiver)}.
     * Note that {@link WebViewStartUpConfig#getBackgroundExecutor()} is only used by WebView to
     * run background startup tasks, not to invoke {@code callback}.
     *
     * @param context  Application Context.
     * @param config   configuration for startup.
     * @param callback the callback triggered when WebView startup is complete or fails. This will
     *                 be called on the main looper ({@link Looper#getMainLooper()}).
     * @see #startUpWebView(Context, WebViewStartUpConfig, Executor, WebViewOutcomeReceiver)
     */
    @AnyThread
    public static void startUpWebView(
            @NonNull Context context,
            @NonNull WebViewStartUpConfig config,
            @NonNull WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException>
                    callback) {
        startUpWebView(context, config, new Handler(Looper.getMainLooper())::post, callback);
    }

    /**
     * Asynchronously trigger WebView startup, invoking {@code callback} on
     * {@code callbackExecutor}.
     * <p>
     * This method functions as
     * {@link #startUpWebView(Context, WebViewStartUpConfig, WebViewOutcomeReceiver)}, but invokes
     * {@code callback} on the provided {@code callbackExecutor} instead of the main looper.
     * <p>
     * Note that {@code callbackExecutor} only controls where {@code callback} is invoked, whereas
     * {@link WebViewStartUpConfig#getBackgroundExecutor()} is used by WebView to run background
     * startup tasks.
     *
     * @param context          Application Context.
     * @param config           configuration for startup.
     * @param callbackExecutor the {@link Executor} on which {@code callback} will be invoked.
     * @param callback         the callback triggered when WebView startup is complete or fails.
     * @see #startUpWebView(Context, WebViewStartUpConfig, WebViewOutcomeReceiver)
     */
    @SuppressLint("UnsafeOptInUsageError")
    @SuppressWarnings("deprecation")
    @AnyThread
    public static void startUpWebView(
            @NonNull Context context,
            @NonNull WebViewStartUpConfig config,
            @NonNull Executor callbackExecutor,
            @NonNull WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException>
                    callback) {
        config.getBackgroundExecutor().execute(() -> {
            // Invoke provider init.
            WebViewGlueCommunicator.getWebViewClassLoader();
            // V2: If the ASYNC_WEBVIEW_STARTUP_V2 feature is supported, we call
            // the new version of the API which supports WebViewOutcomeReceiver.
            if (WebViewFeatureInternal.ASYNC_WEBVIEW_STARTUP_V2.isSupportedByWebView()) {
                getFactory().startUpWebView(config, callbackExecutor, callback);
                return;
            }
            // V1: If the ASYNC_WEBVIEW_STARTUP feature is supported, we call
            // the old version of the API and adapt the callback.
            if (WebViewFeatureInternal.ASYNC_WEBVIEW_STARTUP.isSupportedByWebView()) {
                getFactory().startUpWebView(
                        config, callbackExecutor, (WebViewStartUpCallback) callback::onResult);
                return;
            }
            // Default: If none of the async startup features are supported, we
            // fallback to calling getDefaultUserAgent if requested.
            if (config.shouldRunUiThreadStartUpTasks()) {
                // This method implicitly does WebView startup.
                WebSettings.getDefaultUserAgent(context.getApplicationContext());
            } else {
                // On versions of WebView without the underlying support for the API the only part
                // of startup we can do without blocking the UI thread already happened during
                // `getWebViewClassLoader` above and so there's nothing more to do.
            }
            // Trigger the callback using the provided executor.
            // The framework doesn't support providing any diagnostic information, therefore,
            // returning `null` for every method.
            callbackExecutor.execute(
                    () -> callback.onResult(new NullReturningWebViewStartUpResult()));
        });
    }

    /**
     * Sets the default {@link TrafficStats} tag to use when accounting socket traffic
     * caused by WebView. If set, this tag is global for all requests sent by the WebView library
     * within your app.
     *
     * <p>If no tag is set (e.g. this method isn't called), then Android accounts for the socket
     * traffic caused by WebView as if the tag value were set to 0. See
     * {@link TrafficStats#setThreadStatsTag(int)} for more information.
     *
     * <p><b>NOTE</b>: Setting a tag disallows sharing of sockets with requests with other tags,
     * which may adversely affect performance by prohibiting connection sharing. In other words, use
     * of multiplexed sockets (e.g. HTTP/2 and QUIC) will only be allowed if all requests have
     * the same socket tag. To minimize impact, you should not change the value of this tag often.
     *
     * @param tag the tag value used when accounting for socket traffic caused by the WebView
     *            library in your app. <em>Tags between {@code 0xFFFFFF00} and {@code 0xFFFFFFFF}
     *            are reserved and used internally by system services like
     *            {@link DownloadManager} when performing traffic on behalf of an
     *            application</em>.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#DEFAULT_TRAFFICSTATS_TAGGING} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @AnyThread
    @RequiresFeature(name = WebViewFeature.DEFAULT_TRAFFICSTATS_TAGGING,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    public static void setDefaultTrafficStatsTag(int tag) {
        final ApiFeature.NoFramework feature = WebViewFeatureInternal.DEFAULT_TRAFFICSTATS_TAGGING;
        if (feature.isSupportedByWebView()) {
            getFactory().getStatics().setDefaultTrafficStatsTag(tag);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    private static class NullReturningWebViewStartUpResult implements WebViewStartUpResult {
        @Override
        public Long getTotalTimeInUiThreadMillis() {
            return null;
        }

        @Override
        public Long getMaxTimePerTaskInUiThreadMillis() {
            return null;
        }

        @Override
        public List<StartUpLocation> getUiThreadBlockingStartUpLocations() {
            return null;
        }

        @Override
        public List<StartUpLocation> getNonUiThreadBlockingStartUpLocations() {
            return null;
        }
    }

    /**
     * Starts a URL prerender request for this WebView. Must be called from the UI thread.
     * <p>
     * This WebView will match a prerender request to a navigation, such as a call to
     * {@link WebView#loadUrl(String)} or a click on a hyperlink. The matching
     * behavior is as follows:
     * <ul>
     *   <li>By default, if the server does not provide a {@code No-Vary-Search} HTTP header, an
     *       exact URL match is required.
     *   <li>If the server provides a {@code No-Vary-Search} HTTP header, matching will be performed
     *       according to the rules specified by the header. See the
     *       <a href="https://developer.chrome.com/docs/web-platform/prerender-pages#no-vary-search">
     *       prerender documentation</a> for more details.
     * </ul>
     * To customize this behavior on the client side, use the overload that accepts
     * {@link PrerenderParameters}.
     * <p>
     * If a prerender request is matched, WebView will use the prerendered page. This includes
     * requests that are still in progress. If no match is found, the URL will be handled normally
     * (i.e., through a new network request).
     * <p>
     * Applications will still be responsible for calling
     * {@link WebView#loadUrl(String)} to display web contents
     * in a WebView.
     * <p>
     * A prerendered page can also match a navigation initiated by clicking a
     * hyperlink.
     * <p>
     * Only supports HTTPS scheme.
     * <p>
     * The {@link CancellationSignal} will make the best effort to cancel an
     * in-flight prerender request; however cancellation it is not guaranteed.
     *
     * @param webView            the WebView for which we trigger the prerender request.
     * @param url                the url associated with the prerender request.
     * @param cancellationSignal used to trigger prerender cancellation.
     * @param callbackExecutor   the executor to resolve the callback with.
     * @param callback           callbacks for reporting result back to application.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#PRERENDER_WITH_URL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @RequiresFeature(name = WebViewFeature.PRERENDER_WITH_URL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    public static void prerenderUrlAsync(
            @NonNull WebView webView,
            @NonNull String url,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor callbackExecutor,
            @NonNull PrerenderOperationCallback callback) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PRERENDER_WITH_URL;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).prerenderUrlAsync(url, cancellationSignal, callbackExecutor,
                    callback);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * The same as
     * {@link WebViewCompat#prerenderUrlAsync(WebView, String, CancellationSignal, Executor,
     * PrerenderOperationCallback)},
     * but allows customizing the request by providing {@link SpeculativeLoadingParameters}.
     * <p>
     * When {@link SpeculativeLoadingParameters} are provided, they determine the URL matching
     * behavior, taking precedence over the default behavior or any {@code No-Vary-Search} header
     * sent by the server. See {@link SpeculativeLoadingParameters} for more details on how to
     * configure the matching algorithm.
     *
     * @param webView            the WebView for which we trigger the prerender request.
     * @param url                the url associated with the prerender request.
     * @param cancellationSignal used to trigger prerender cancellation.
     * @param callbackExecutor   the executor to resolve the callback with.
     * @param params             parameters to customize the prerender request and its matching
     *                           behavior.
     * @param callback           callbacks for reporting result back to application.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#PRERENDER_WITH_URL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @deprecated use {@link #prerenderUrlAsync(WebView, String, CancellationSignal, Executor,
     * PrerenderParameters, PrerenderOperationCallback)} instead.
     */
    @RequiresFeature(name = WebViewFeature.PRERENDER_WITH_URL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    @Profile.ExperimentalUrlPrefetch
    @Deprecated
    public static void prerenderUrlAsync(
            @NonNull WebView webView,
            @NonNull String url,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor callbackExecutor,
            @NonNull SpeculativeLoadingParameters params,
            @NonNull PrerenderOperationCallback callback) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PRERENDER_WITH_URL;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).prerenderUrlAsync(url, cancellationSignal, callbackExecutor,
                    params,
                    callback);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * The same as
     * {@link WebViewCompat#prerenderUrlAsync(WebView, String, CancellationSignal, Executor,
     * PrerenderOperationCallback)},
     * but allows customizing the request by providing {@link PrerenderParameters}.
     * <p>
     * When {@link PrerenderParameters} are provided, they determine the URL matching
     * behavior, taking precedence over the default behavior or any {@code No-Vary-Search} header
     * sent by the server. See {@link PrerenderParameters} for more details on how to
     * configure the matching algorithm.
     *
     * @param webView            the WebView for which we trigger the prerender request.
     * @param url                the url associated with the prerender request.
     * @param cancellationSignal used to trigger prerender cancellation.
     * @param callbackExecutor   the executor to resolve the callback with.
     * @param params             parameters to customize the prerender request and its matching
     *                           behavior.
     * @param callback           callbacks for reporting result back to application.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#PRERENDER_WITH_URL} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @RequiresFeature(name = WebViewFeature.PRERENDER_WITH_URL,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    @Profile.ExperimentalUrlPrefetch
    public static void prerenderUrlAsync(
            @NonNull WebView webView,
            @NonNull String url,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor callbackExecutor,
            @NonNull PrerenderParameters params,
            @NonNull PrerenderOperationCallback callback) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.PRERENDER_WITH_URL;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).prerenderUrlAsync(url, cancellationSignal, callbackExecutor,
                    params,
                    callback);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Navigates the provided WebView to the given url, with configuration
     * provided by {@link NavigationParameters}.
     *
     * <p>
     * Note that this method is more flexible than {@link WebView#loadUrl},
     * with more features available on the builder and different header handling,
     * (see {@link NavigationParameters.Builder#addAdditionalHeader(String, String)}).
     *
     * <p>
     * Note that this method will also cause the prefetch queue to be drained if
     * the {@link WebViewFeature#WEBVIEW_NAVIGATE_DRAIN_PREFETCH} feature is supported.
     * This can be checked using {@link WebViewFeature#isFeatureSupported}.
     *
     * @param webview The WebView to perform the navigation on.
     * @param url The URL to load.
     * @param params The navigation parameters.
     * @return Navigation object that can be used to track progress through
     *         NavigationListener callbacks.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#WEBVIEW_NAVIGATE_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @RequiresFeature(name = WebViewFeature.WEBVIEW_NAVIGATE_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalNavigate
    public static @NonNull Navigation navigate(@NonNull WebView webview,
            @NonNull String url, @NonNull NavigationParameters params) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.WEBVIEW_NAVIGATE_V1;
        if (feature.isSupportedByWebView()) {
            return getProvider(webview).navigate(url, params);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Saves the state of the provided WebView, such as for use with
     * {@link Activity#onSaveInstanceState}. This is an extension of
     * {@link WebView#saveState(Bundle)} and the returned state can be restored through
     * {@link WebView#restoreState(Bundle)}.
     *
     * @param webView             the {@link WebView} whose state is to be saved.
     * @param outState            the {@link Bundle} to store the state in.
     * @param maxSizeBytes        the maximum size (in bytes) that the returned state can be. If the
     *                            WebView contains more state, history entries further back will
     *                            not be saved.
     * @param includeForwardState whether to include entries that can only be reached through going
     *                            forward in history (such as through {@link WebView#goForward()}.
     *                            Some apps don't give the user a way to go forward, so won't need
     *                            to save the forward history.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#SAVE_STATE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @RequiresFeature(name = WebViewFeature.SAVE_STATE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    public static void saveState(@NonNull WebView webView,
            @NonNull Bundle outState,
            @IntRange(from = 1) int maxSizeBytes,
            boolean includeForwardState) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SAVE_STATE;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).saveState(outState, maxSizeBytes, includeForwardState);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Serializes the navigation state of the provided WebView into a byte array that can be
     * written to persistent storage.
     *
     * <p>Use this instead of {@link #saveState(WebView, Bundle, int, boolean)} when the state has
     * to be persisted to disk.
     *
     * <p>Restore the state with {@link #restoreState(WebView, byte[])}.
     *
     * <p>The returned state is in an unspecified format and should only be passed to
     * {@link #restoreState(WebView, byte[])}. It isn't encrypted and may contain sensitive data,
     * such as URLs and form data, so it should be stored securely.
     *
     * @param webView             the {@link WebView} whose state is to be serialized.
     * @param maxSizeBytes        the maximum size (in bytes) that the returned state can be. If the
     *                            WebView contains more state, some state (such as history entries)
     *                            will be left out.
     * @param includeForwardState whether to include entries that can only be reached through going
     *                            forward in history (such as through {@link WebView#goForward()}).
     *                            Some apps don't give the user a way to go forward, so won't need
     *                            to save the forward history.
     * @return the serialized state, or {@code null} if there is nothing to save (the WebView hasn't
     *     committed a navigation yet), the state doesn't fit in {@code maxSizeBytes}, or the
     *     WebView has been destroyed.
     * @throws IllegalArgumentException if {@code maxSizeBytes} is less than 1.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#SERIALIZE_STATE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #restoreState(WebView, byte[])
     */
    @RequiresFeature(name = WebViewFeature.SERIALIZE_STATE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    public static byte @Nullable [] serializeState(@NonNull WebView webView,
            @IntRange(from = 1) int maxSizeBytes,
            boolean includeForwardState) {
        if (maxSizeBytes < 1) {
            throw new IllegalArgumentException(
                    "maxSizeBytes must be at least 1, but was " + maxSizeBytes + ".");
        }
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SERIALIZE_STATE;
        if (feature.isSupportedByWebView()) {
            checkThread(webView);
            return getProvider(webView).serializeState(maxSizeBytes, includeForwardState);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Restores the navigation state of the provided WebView from a byte array returned by
     * {@link #serializeState(WebView, int, boolean)}. If this returns {@code true}, the WebView
     * starts loading the current entry of the restored history.
     *
     * <p>As with {@link WebView#restoreState(Bundle)}, this must be called before the WebView has
     * loaded anything.
     *
     * <p>A state returned by {@link #serializeState(WebView, int, boolean)} can be restored by the
     * same or a later version of WebView. If the state can't be restored, for example because it
     * was produced by a newer version of WebView, this returns {@code false} and leaves the
     * WebView unchanged.
     *
     * @param webView the {@link WebView} to restore the state into.
     * @param state   a state returned by {@link #serializeState(WebView, int, boolean)}.
     * @return {@code true} if the state was restored, {@code false} otherwise.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#SERIALIZE_STATE} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #serializeState(WebView, int, boolean)
     */
    @RequiresFeature(name = WebViewFeature.SERIALIZE_STATE,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    @CheckResult
    public static boolean restoreState(@NonNull WebView webView, byte @NonNull [] state) {
        Objects.requireNonNull(state);
        ApiFeature.NoFramework feature = WebViewFeatureInternal.SERIALIZE_STATE;
        if (feature.isSupportedByWebView()) {
            checkThread(webView);
            return getProvider(webView).restoreState(state);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds a {@link NavigationListener} to the given {@link WebView}.
     *
     * <p>A listener can only be added to a WebView once. Attempting to add the same listener to the
     * same WebView twice will result in an {@link IllegalStateException}.
     *
     * @param webView  The {@link WebView} to set the client for.
     * @param executor {@link Executor} where callbacks to the {@code listener} will be executed.
     * @param listener The {@link NavigationListener} to add.
     * @throws IllegalStateException         if the {@code listener} has already been added to the
     *                                       {@code webView}.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#NAVIGATION_LISTENER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @RequiresFeature(name = WebViewFeature.NAVIGATION_LISTENER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    public static void addNavigationListener(@NonNull WebView webView, @NonNull Executor executor,
            @NonNull NavigationListener listener) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.NAVIGATION_LISTENER;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).addNavigationListener(executor, listener);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds a {@link NavigationListener} to the given {@link WebView}.
     *
     * <p>A listener can only be added to a WebView once. Attempting to add the same listener to the
     * same WebView twice will result in an {@link IllegalStateException}.
     *
     * <p>The callback will be executed on the main thread using
     * {@link Looper#getMainLooper()}. To specify the execution thread, use
     * {@link #addNavigationListener(WebView, Executor, NavigationListener)}.
     *
     * @param webView  The {@link WebView} to set the client for.
     * @param listener The {@link NavigationListener} to add.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#NAVIGATION_LISTENER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #addNavigationListener(WebView, Executor, NavigationListener)
     */
    @RequiresFeature(name = WebViewFeature.NAVIGATION_LISTENER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    public static void addNavigationListener(@NonNull WebView webView,
            @NonNull NavigationListener listener) {
        addNavigationListener(webView, new Handler(Looper.getMainLooper())::post,
                listener);
    }


    /**
     * Removes a {@link NavigationListener} from the given {@link WebView}.
     *
     * <p>This method does nothing, if the {@code listener} has not previously been added with
     * {@link #addNavigationListener(WebView, Executor, NavigationListener)}.
     *
     * @param webView  The {@link WebView} to set the client for.
     * @param listener The {@link NavigationListener} to remove.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#NAVIGATION_LISTENER} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #addNavigationListener(WebView, Executor, NavigationListener)
     */
    @RequiresFeature(name = WebViewFeature.NAVIGATION_LISTENER,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @UiThread
    public static void removeNavigationListener(@NonNull WebView webView,
            @NonNull NavigationListener listener) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.NAVIGATION_LISTENER;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).removeNavigationListener(listener);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Registers a callback to observe Google account change events on the specified
     * {@link WebView}.
     *
     * <p>If a callback is set, users will not be able to change their Google account in this
     * {@link WebView}. When the user attempts to change their account (e.g. logging out or adding
     * a new account), the callback will instead be invoked on the given {@code executor}.
     *
     * <p>When this callback is set, Google account user interfaces will not present the option for
     * users to add accounts or switch to incognito mode.
     *
     * <p>If the logged-in user changes, call this method again with a new {@code accountId} to
     * update the value.
     *
     * <p><b>Privacy</b>
     * <p>When active, this API will attach an {@code X-Chrome-Connected} header on all requests to
     * Google-owned domains. The header will include the value of {@code accountId} on requests to
     * {@code drive.google.com} and {@code docs.google.com}, but not on requests to any other
     * domains. On all other requests, the information will be non-identifying.
     *
     * @param webView   The {@link WebView} to attach to.
     * @param accountId The logged-in user Google account ID. Set to {@code null} if no user is
     *                  logged in.
     * @param executor  The {@link Executor} to call the {@code callback} on.
     * @param callback  The callback implementation.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GOOGLE_ACCOUNTS_CALLBACK_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.GOOGLE_ACCOUNTS_CALLBACK_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalGoogleAccountsCallback
    @UiThread
    public static void setGoogleAccountsCallback(
            @NonNull WebView webView,
            @Nullable String accountId,
            @NonNull Executor executor,
            @NonNull Consumer<GoogleAccountsEvent> callback) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.GOOGLE_ACCOUNTS_CALLBACK;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).setGoogleAccountsCallback(accountId, executor, callback);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Registers a callback to observe Google account change events on the specified
     * {@link WebView}.
     *
     * <p>The callback will be executed on the main thread using {@link Looper#getMainLooper()}. To
     * specify the execution thread, use
     * {@link #setGoogleAccountsCallback(WebView, String, Executor, Consumer)}.
     *
     * @param webView   The {@link WebView} to attach to.
     * @param accountId The logged-in user Google account ID. Set to {@code null} if no user is
     *                  logged in.
     * @param callback  The callback implementation.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GOOGLE_ACCOUNTS_CALLBACK_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #setGoogleAccountsCallback(WebView, String, Executor, Consumer)
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.GOOGLE_ACCOUNTS_CALLBACK_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalGoogleAccountsCallback
    @UiThread
    public static void setGoogleAccountsCallback(
            @NonNull WebView webView,
            @Nullable String accountId,
            @NonNull Consumer<GoogleAccountsEvent> callback) {
        setGoogleAccountsCallback(webView, accountId, new Handler(Looper.getMainLooper())::post,
                callback);
    }

    /**
     * Clears any Google accounts callback set via {@link #setGoogleAccountsCallback} on the
     * specified {@link WebView}.
     *
     * @param webView The {@link WebView} to clear the callback from.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#GOOGLE_ACCOUNTS_CALLBACK_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #setGoogleAccountsCallback(WebView, String, Executor, Consumer)
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.GOOGLE_ACCOUNTS_CALLBACK_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalGoogleAccountsCallback
    @UiThread
    public static void clearGoogleAccountsCallback(@NonNull WebView webView) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.GOOGLE_ACCOUNTS_CALLBACK;
        if (feature.isSupportedByWebView()) {
            getProvider(webView).clearGoogleAccountsCallback();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Registers a {@link HeaderInterceptor} for requests originating from the given
     * {@link WebView} that match the provided {@link RequestMatcher}.
     *
     * <p>See {@link HeaderInterceptor} for detailed semantics and why
     * {@link Profile#addHeaderInterceptor(RequestMatcher, HeaderInterceptor)} or
     * {@link Profile#addCustomHeader(CustomHeader)} should generally be preferred.
     *
     * @param webView     The {@link WebView} instance to register the interceptor on.
     * @param matcher     The {@link RequestMatcher} defining which requests should be intercepted.
     * @param interceptor The {@link HeaderInterceptor} to invoke for matching requests.
     * @return A {@link HeaderInterceptorHandle} that can be used to remove this interceptor.
     * @throws IllegalArgumentException      if one or more URL patterns in {@code matcher} cannot
     *                                       be parsed.
     * @throws UnsupportedOperationException if the {@link WebViewFeature#HEADER_INTERCEPTOR}
     *                                       feature is not supported. This should be checked before
     *                                       use with {@link WebViewFeature#isFeatureSupported}.
     * @see HeaderInterceptor
     */
    @RequiresFeature(
            name = WebViewFeature.HEADER_INTERCEPTOR,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalHeaderInterceptor
    @UiThread
    public static @NonNull HeaderInterceptorHandle addHeaderInterceptor(
            @NonNull WebView webView,
            @NonNull RequestMatcher matcher,
            @NonNull HeaderInterceptor interceptor) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.HEADER_INTERCEPTOR;
        if (feature.isSupportedByWebView()) {
            return getProvider(webView).addHeaderInterceptor(matcher, interceptor);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Sets the handler that receives the downloads started in {@code webView}, replacing any
     * previously set handler.
     *
     * <p>Setting a handler opts {@code webView} into the WebView-managed download API: WebView
     * carries out each download itself, and the handler decides where the file is saved. The
     * handler takes precedence over the {@link android.webkit.DownloadListener} set with
     * {@link WebView#setDownloadListener(android.webkit.DownloadListener)}, which is not called
     * while a handler is set. Other {@link WebView} instances are not affected.
     *
     * <p>For each download, {@code handler} is called once, on {@code executor}, with the
     * {@link WebView} that started the download and a {@link WebDownload} that describes it. The
     * handler must eventually call either {@link WebDownload#saveTo} or
     * {@link WebDownload#cancel()}. It may return before deciding, and keep the
     * {@link WebDownload} to decide later, for example after showing a file picker.
     *
     * @param webView  the {@link WebView} to set the handler on.
     * @param executor the {@link Executor} on which {@code handler} is called.
     * @param handler  the {@link DownloadHandler} that receives each new download.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#DOWNLOAD_HANDLER_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #setDownloadHandler(WebView, DownloadHandler)
     * @see #clearDownloadHandler(WebView)
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.DOWNLOAD_HANDLER_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalDownloadHandler
    @UiThread
    public static void setDownloadHandler(
            @NonNull WebView webView,
            @NonNull Executor executor,
            @NonNull DownloadHandler handler) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.DOWNLOAD_HANDLER;
        if (feature.isSupportedByWebView()) {
            checkThread(webView);
            getProvider(webView).setDownloadHandler(executor, handler);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Sets the handler that receives the downloads started in {@code webView}, replacing any
     * previously set handler.
     *
     * <p>{@code handler} is called on the UI thread. To call it on another thread, use
     * {@link #setDownloadHandler(WebView, Executor, DownloadHandler)}, which describes the
     * behavior in detail.
     *
     * @param webView the {@link WebView} to set the handler on.
     * @param handler the {@link DownloadHandler} that receives each new download.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#DOWNLOAD_HANDLER_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #setDownloadHandler(WebView, Executor, DownloadHandler)
     * @see #clearDownloadHandler(WebView)
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.DOWNLOAD_HANDLER_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalDownloadHandler
    @UiThread
    public static void setDownloadHandler(
            @NonNull WebView webView,
            @NonNull DownloadHandler handler) {
        setDownloadHandler(webView, Runnable::run, handler);
    }

    /**
     * Clears the handler set on {@code webView} with {@link #setDownloadHandler}.
     *
     * <p>Downloads that {@code webView} starts afterwards go to the
     * {@link android.webkit.DownloadListener} set with
     * {@link WebView#setDownloadListener(android.webkit.DownloadListener)}, if any. Downloads
     * that were already passed to the handler are not affected.
     *
     * @param webView the {@link WebView} to clear the handler from.
     * @throws UnsupportedOperationException if the
     *     {@link WebViewFeature#DOWNLOAD_HANDLER_EXPERIMENTAL_V1} feature is not supported.
     *     This should be checked before use with {@link WebViewFeature#isFeatureSupported}.
     * @see #setDownloadHandler(WebView, Executor, DownloadHandler)
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.DOWNLOAD_HANDLER_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalDownloadHandler
    @UiThread
    public static void clearDownloadHandler(@NonNull WebView webView) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.DOWNLOAD_HANDLER;
        if (feature.isSupportedByWebView()) {
            checkThread(webView);
            getProvider(webView).clearDownloadHandler();
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }

    /**
     * Adds an externally controlled Variations ID for the current app session.
     *
     * <p>Associates WebView telemetry (such as usage metrics and crash reports, subject to existing
     * user consent) with an experiment known to the active WebView provider. Data supplied to
     * this API is sent to the active WebView provider and may be collected and retained according
     * to the provider's telemetry policies.
     *
     * <p>Must be called before WebView starts up; calls made after WebView startup are silently
     * ignored. WebView startup can be triggered subtly by various {@link WebView} or
     * {@code androidx.webkit} methods, not only constructing a {@link WebView}. Calling this
     * method does not trigger WebView startup.
     *
     * <p>Multiple IDs may be added, and repeated calls with the same ID are safe. This method does
     * not alter WebView behavior or {@link #getVariationsHeader()}, requires no
     * {@link WebViewFeature} check, and never throws exceptions. Unrecognized IDs and calls on
     * unsupported WebView providers are silently ignored. Calls are thread-safe, process-global,
     * and session-ephemeral (not persisted across sessions beyond pending telemetry reports).
     *
     * @param id externally controlled Variations ID to add for the current session
     */
    @AnyThread
    @ExperimentalVariations
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static void addVariationsId(int id) {
        VariationsIdBuffer.add(id);
    }

    /**
     * Sets how much of an edge of the {@link WebView} is covered by an opaque bar that the app
     * draws over it, such as a collapsible top toolbar.
     *
     * <p>The WebView keeps its size while the bar moves: the page is drawn below the covered
     * region, touch events follow it, and fixed/sticky elements stay aligned.
     *
     * <p>Each call passes two pixel heights for {@code type}:
     * <ul>
     * <li>{@code visualInset}: how much of the edge is currently covered. Cheap to update on every
     * animation frame before the WebView draws (calls after draw take effect on the next frame)
     * and never triggers a Blink layout.</li>
     * <li>{@code layoutInset}: the bar height the web page is laid out for. Expensive: changing it
     * triggers a Blink layout pass and updates the CSS dynamic viewport height ({@code dvh}),
     * {@code window.innerHeight}, {@code window.resize}, and hit testing. Keep it constant while
     * dragging or animating; set it to the bar height when shown and {@code 0} once the bar is
     * fully hidden (or when the bar's size changes).</li>
     * </ul>
     *
     * <p>WebView remembers the last positive {@code layoutInset} as the bar's full height for
     * CSS small and large viewport height units ({@code svh} and {@code lvh}) and clamps
     * {@code visualInset} to it, including while {@code layoutInset} is {@code 0} so expanding
     * the bar back from hidden still tracks smoothly before layout runs. If no positive
     * {@code layoutInset} has been passed yet, {@code visualInset} clamps to {@code 0}.
     *
     * <p>For a bar that starts hidden, pass {@code visualInset = 0} with {@code layoutInset} set
     * to the bar's full height first, then animate {@code visualInset}. Passing an intermediate
     * positive {@code layoutInset} lays the page out at that height and replaces the remembered
     * full height; if the bar later grows taller, raise {@code layoutInset} before raising
     * {@code visualInset} past it to avoid a one-frame jump on scrolled pages.
     *
     * <p>While the page is in HTML fullscreen (via
     * {@link android.webkit.WebChromeClient#onShowCustomView}), WebView temporarily ignores both
     * insets so fullscreen content fills the whole view, and restores them when fullscreen exits.
     *
     * @param webView the {@link WebView} that the bar covers.
     * @param type the edge the bar covers (currently {@link #INSET_TYPE_TOP}).
     * @param visualInset how much of the edge is currently covered, in pixels.
     * @param layoutInset the bar height that the page is laid out for, in pixels.
     * @throws IllegalArgumentException if {@code type} is unsupported or if {@code visualInset}
     *     or {@code layoutInset} is negative.
     * @throws UnsupportedOperationException if {@link WebViewFeature#INSET_EXPERIMENTAL_V1} is
     *     not supported.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresFeature(
            name = WebViewFeature.INSET_EXPERIMENTAL_V1,
            enforcement = "androidx.webkit.WebViewFeature#isFeatureSupported")
    @ExperimentalInset
    @UiThread
    public static void setInset(
            @NonNull WebView webView,
            @InsetType int type,
            @Px @IntRange(from = 0) int visualInset,
            @Px @IntRange(from = 0) int layoutInset) {
        ApiFeature.NoFramework feature = WebViewFeatureInternal.INSET_V1;
        if (feature.isSupportedByWebView()) {
            checkThread(webView);
            getProvider(webView).setInset(type, visualInset, layoutInset);
        } else {
            throw WebViewFeatureInternal.getUnsupportedOperationException();
        }
    }
    private static WebViewProviderFactory getFactory() {
        return WebViewGlueCommunicator.getFactory();
    }

    private static WebViewProviderBoundaryInterface createProvider(WebView webview) {
        return getFactory().createWebView(webview);
    }

    @SuppressWarnings({"JavaReflectionMemberAccess", "PrivateApi"})
    private static void checkThread(WebView webview) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Looper webViewLooper = ApiHelperForP.getWebViewLooper(webview);
            if (webViewLooper != Looper.myLooper()) {
                throw new RuntimeException("A WebView method was called on thread '"
                        + Thread.currentThread().getName() + "'. "
                        + "All WebView methods must be called on the same thread. "
                        + "(Expected Looper " + webViewLooper + " called on "
                        + Looper.myLooper() + ", FYI main Looper is " + Looper.getMainLooper()
                        + ")");
            }
        } else {
            try {
                Method checkThreadMethod = WebView.class.getDeclaredMethod("checkThread");
                checkThreadMethod.setAccessible(true);
                // WebView.checkThread() performs some logging and potentially throws an exception
                // if WebView is used on the wrong thread.
                checkThreadMethod.invoke(webview);
            } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        }
    }

    // The indentation rules in the linter states this needs 12 spaces of indentation.
    @VisibleForTesting
    /*package*/ static WeakHashMap<WebView, WebViewProviderAdapter>
            getProviderAdapterCacheForTesting() {
        return sProviderAdapterCache;
    }
}
