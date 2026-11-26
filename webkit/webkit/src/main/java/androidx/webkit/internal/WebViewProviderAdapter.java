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

package androidx.webkit.internal;

import android.annotation.SuppressLint;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.UiThread;
import androidx.webkit.DownloadHandler;
import androidx.webkit.GoogleAccountsEvent;
import androidx.webkit.HeaderInterceptor;
import androidx.webkit.HeaderInterceptorHandle;
import androidx.webkit.JavaScriptExecutionWorld;
import androidx.webkit.Navigation;
import androidx.webkit.NavigationListener;
import androidx.webkit.NavigationParameters;
import androidx.webkit.PrerenderException;
import androidx.webkit.PrerenderOperationCallback;
import androidx.webkit.PrerenderParameters;
import androidx.webkit.Profile;
import androidx.webkit.RequestMatcher;
import androidx.webkit.SpeculativeLoadingParameters;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebMessagePortCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewRenderProcess;
import androidx.webkit.WebViewRenderProcessClient;

import org.chromium.support_lib_boundary.WebViewProviderBoundaryInterface;
import org.chromium.support_lib_boundary.util.BoundaryInterfaceReflectionUtil;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationHandler;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Adapter for WebViewProviderBoundaryInterface providing the functionality expected of
 * WebViewCompat, this adapter is the support library version of
 * {@code android.webkit.WebViewProvider}.
 */
@SuppressWarnings("JavadocReference") // WebViewProvider is hidden.
public class WebViewProviderAdapter {
    final WebViewProviderBoundaryInterface mImpl;

    public WebViewProviderAdapter(@NonNull WebViewProviderBoundaryInterface impl) {
        mImpl = impl;
    }

    /**
     * Adapter method WebViewCompat.insertVisualStateCallback().
     */
    public void insertVisualStateCallback(
            long requestId, WebViewCompat.@NonNull VisualStateCallback callback) {
        mImpl.insertVisualStateCallback(requestId,
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new VisualStateCallbackAdapter(callback)));
    }

    /**
     * Adapter method for {@link WebViewCompat#createWebMessageChannel(WebView)}.
     */
    public WebMessagePortCompat @NonNull [] createWebMessageChannel() {
        InvocationHandler[] invocationHandlers = mImpl.createWebMessageChannel();
        WebMessagePortCompat[] messagePorts = new WebMessagePortCompat[invocationHandlers.length];
        for (int n = 0; n < invocationHandlers.length; n++) {
            messagePorts[n] = new WebMessagePortImpl(invocationHandlers[n]);
        }
        return messagePorts;
    }

    /**
     * Adapter method for {@link WebViewCompat#postWebMessage(WebView, WebMessageCompat, Uri)}.
     */
    public void postWebMessage(@NonNull WebMessageCompat message, @NonNull Uri targetOrigin) {
        mImpl.postMessageToMainFrame(
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new WebMessageAdapter(message)), targetOrigin);
    }

    /**
     * Adapter method for {@link
     * WebViewCompat#addWebMessageListener(WebView, String, Set, WebViewCompat.WebMessageListener)}.
     */
    public void addWebMessageListener(@NonNull String jsObjectName,
            String @NonNull [] allowedOriginRules,
            WebViewCompat.@NonNull WebMessageListener listener) {
        mImpl.addWebMessageListener(jsObjectName, allowedOriginRules,
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new WebMessageListenerAdapter(listener)));
    }

    /**
     * Adapter method for {@link
     * WebViewCompat#addWebMessageListener(WebView, String, Set, JavaScriptExecutionWorld, WebViewCompat.WebMessageListener)
     * }
     */
    public @NonNull ScriptHandlerImpl addDocumentStartJavaScript(
            @NonNull String script, String @NonNull [] allowedOriginRules) {
        return ScriptHandlerImpl.toScriptHandler(
                mImpl.addDocumentStartJavaScript(script, allowedOriginRules));
    }

    /**
     * Adapter method for {@link WebViewCompat#removeWebMessageListener(WebView, String)}.
     */
    public void removeWebMessageListener(@NonNull String jsObjectName) {
        mImpl.removeWebMessageListener(jsObjectName);
    }

    /**
     * Adapter method for {@link WebViewCompat#getWebViewClient(WebView)}.
     */
    public @NonNull WebViewClient getWebViewClient() {
        return mImpl.getWebViewClient();
    }

    /**
     * Adapter method for {@link WebViewCompat#getWebChromeClient(WebView)}.
     */
    public @Nullable WebChromeClient getWebChromeClient() {
        return mImpl.getWebChromeClient();
    }

    /**
     * Adapter method for {@link WebViewCompat#getWebViewRenderProcess(WebView)}.
     */
    public @Nullable WebViewRenderProcess getWebViewRenderProcess() {
        return WebViewRenderProcessImpl.forInvocationHandler(mImpl.getWebViewRenderer());
    }

    /**
     * Adapter method for {@link WebViewCompat#getWebViewRenderProcessClient(WebView)}.
     */
    public @Nullable WebViewRenderProcessClient getWebViewRenderProcessClient() {
        InvocationHandler handler = mImpl.getWebViewRendererClient();
        if (handler == null) return null;
        return ((WebViewRenderProcessClientAdapter)
                BoundaryInterfaceReflectionUtil.getDelegateFromInvocationHandler(
                        handler)).getWebViewRenderProcessClient();
    }

    /**
     * Adapter method for {@link
     * WebViewCompat#setWebViewRenderProcessClient(WebView, Executor, WebViewRenderProcessClient)}.
     */
    // WebViewRenderProcessClient is a callback class, so it should be last. See
    // https://issuetracker.google.com/issues/139770271.
    @SuppressLint("LambdaLast")
    public void setWebViewRenderProcessClient(@Nullable Executor executor,
            @Nullable WebViewRenderProcessClient client) {
        InvocationHandler handler = client != null
                ? BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new WebViewRenderProcessClientAdapter(executor, client))
                : null;
        mImpl.setWebViewRendererClient(handler);
    }

    /**
     * Adapter method for {@link WebViewCompat#setProfile(WebView, String)}.
     */
    public void setProfileWithName(@NonNull String profileName) {
        mImpl.setProfile(profileName);
    }

    /**
     * Adapter method for {@link WebViewCompat#getProfile(WebView)}.
     */
    public @NonNull Profile getProfile() {
        return ProfileImpl.forInvocationHandler(mImpl.getProfile());
    }

    /**
     * Adapter method for {@link WebViewCompat#isAudioMuted(WebView)}.
     */
    public boolean isAudioMuted() {
        return mImpl.isAudioMuted();
    }

    /**
     * Adapter method for {@link WebViewCompat#setAudioMuted(WebView, boolean)}.
     */
    public void setAudioMuted(boolean mute) {
        mImpl.setAudioMuted(mute);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#prerenderUrlAsync(WebView, String, CancellationSignal, Executor,
     * PrerenderOperationCallback)}.
     */
    public void prerenderUrlAsync(
            @NonNull String url,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor callbackExecutor,
            @NonNull PrerenderOperationCallback callback) {

        ValueCallback<Void> activationCallback = (value) -> {
            // value will always be null.
            callback.onPrerenderActivated();
        };
        ValueCallback<Throwable> errorCallback = (throwable) -> {
            callback.onError(new PrerenderException("Prerender operation failed", throwable));
        };
        mImpl.prerenderUrl(
                url,
                cancellationSignal,
                callbackExecutor,
                activationCallback,
                errorCallback);
    }

    /**
     * Adapter method for
     * {@code WebViewCompat#prerenderUrl(WebView, String, CancellationSignal, Executor,
     * SpeculativeLoadingParameters, PrerenderOperationCallback)}.
     *
     * @deprecated Use
     * {@link #prerenderUrlAsync(String, CancellationSignal, Executor, PrerenderParameters, PrerenderOperationCallback)} instead.
     */
    @Profile.ExperimentalUrlPrefetch
    @Deprecated
    public void prerenderUrlAsync(
            @NonNull String url,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor callbackExecutor,
            @NonNull SpeculativeLoadingParameters params,
            @NonNull PrerenderOperationCallback callback) {

        InvocationHandler paramsBoundaryInterface =
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new SpeculativeLoadingParametersAdapter(params));
        ValueCallback<Void> activationCallback = (value) -> {
            // value will always be null.
            callback.onPrerenderActivated();
        };
        ValueCallback<Throwable> errorCallback = (throwable) -> {
            callback.onError(new PrerenderException("Prerender operation failed", throwable));
        };
        mImpl.prerenderUrl(
                url,
                cancellationSignal,
                callbackExecutor,
                paramsBoundaryInterface,
                activationCallback,
                errorCallback);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#prerenderUrlAsync(WebView, String, CancellationSignal, Executor, PrerenderOperationCallback)}.
     */
    @Profile.ExperimentalUrlPrefetch
    public void prerenderUrlAsync(
            @NonNull String url,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor callbackExecutor,
            @NonNull PrerenderParameters params,
            @NonNull PrerenderOperationCallback callback) {

        InvocationHandler paramsBoundaryInterface =
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new SpeculativeLoadingParametersAdapter(params));
        ValueCallback<Void> activationCallback = (value) -> {
            // value will always be null.
            callback.onPrerenderActivated();
        };
        ValueCallback<Throwable> errorCallback = (throwable) -> {
            callback.onError(new PrerenderException("Prerender operation failed", throwable));
        };
        mImpl.prerenderUrl(
                url,
                cancellationSignal,
                callbackExecutor,
                paramsBoundaryInterface,
                activationCallback,
                errorCallback);
    }

    /**
     * @see WebViewCompat#navigate(WebView, String, NavigationParameters)
     */
    @WebViewCompat.ExperimentalNavigate
    public @NonNull Navigation navigate(@NonNull String url, @NonNull NavigationParameters params) {
        return Navigation.forInvocationHandler(mImpl.navigate(
                url,
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new NavigationParametersAdapter(params))));
    }

    /**
     * Adapter method for {@link WebViewCompat#saveState(WebView, Bundle, int, boolean)}.
     */
    @UiThread
    public void saveState(
            @NonNull Bundle outState,
            int maxSizeBytes,
            boolean includeForwardState) {
        mImpl.saveState(outState, maxSizeBytes, includeForwardState);
    }

    /**
     * Adapter method for {@link WebViewCompat#serializeState(WebView, int, boolean)}.
     */
    @UiThread
    public byte @Nullable [] serializeState(int maxSizeBytes, boolean includeForwardState) {
        return mImpl.serializeState(maxSizeBytes, includeForwardState);
    }

    /**
     * Adapter method for {@link WebViewCompat#restoreState(WebView, byte[])}.
     */
    @UiThread
    public boolean restoreState(byte @NonNull [] state) {
        return mImpl.restoreState(state);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#addNavigationListener(WebView, Executor, NavigationListener)}.
     */
    @UiThread
    public void addNavigationListener(@NonNull Executor executor,
            @NonNull NavigationListener listener) {
        InvocationHandler listenerBoundaryInterface =
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new NavigationListenerAdapter(listener));
        mImpl.addWebViewNavigationListener(executor, listenerBoundaryInterface);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#removeNavigationListener(WebView, NavigationListener)}.
     */
    @UiThread
    public void removeNavigationListener(@NonNull NavigationListener listener) {
        InvocationHandler listenerBoundaryInterface =
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new NavigationListenerAdapter(listener));
        mImpl.removeWebViewNavigationListener(listenerBoundaryInterface);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#getExecutionWorld(WebView, String)}.
     */
    public int getExecutionWorld(@NonNull String name) {
        return mImpl.getJavaScriptWorld(name);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#addJavaScriptOnEvent(WebView, String, int, Set, JavaScriptExecutionWorld)}.
     */
    public @NonNull ScriptHandlerImpl addJavaScriptOnEvent(
            @NonNull String script,
            int injectionEvent,
            @NonNull String[] allowedOriginRules,
            @NonNull String worldName) {
        return ScriptHandlerImpl.toScriptHandler(
                mImpl.addJavaScriptOnEvent(script, allowedOriginRules, injectionEvent, worldName));
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#addWebMessageListener(WebView, String, Set, JavaScriptExecutionWorld, WebViewCompat.WebMessageListener)}.
     */
    public void addWebMessageListener(
            @NonNull String jsObjectName,
            @NonNull String[] allowedOriginRules,
            @NonNull String worldName,
            WebViewCompat.@NonNull WebMessageListener listener) {
        mImpl.addWebMessageListener(jsObjectName, allowedOriginRules,
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new WebMessageListenerAdapter(listener)), worldName);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#removeWebMessageListener(WebView, JavaScriptExecutionWorld, String)}.
     */
    public void removeWebMessageListener(
            @NonNull String jsObjectName,
            @NonNull String worldName) {
        mImpl.removeWebMessageListener(jsObjectName, worldName);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#setGoogleAccountsCallback(WebView, String, Executor, Consumer)}.
     */
    @UiThread
    @WebViewCompat.ExperimentalGoogleAccountsCallback
    public void setGoogleAccountsCallback(
            @Nullable String accountId,
            @NonNull Executor executor,
            @NonNull Consumer<GoogleAccountsEvent> callback) {
        mImpl.setGoogleAccountsCallback(
                accountId != null ? accountId : "",
                executor,
                invocationHandler -> callback.accept(
                        GoogleAccountsEvent.forInvocationHandler(invocationHandler)));
    }

    /**
     * Adapter method for {@link WebViewCompat#clearGoogleAccountsCallback(WebView)}.
     */
    @UiThread
    @WebViewCompat.ExperimentalGoogleAccountsCallback
    public void clearGoogleAccountsCallback() {
        mImpl.clearGoogleAccountsCallback();
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#addHeaderInterceptor(WebView, RequestMatcher, HeaderInterceptor)}.
     */
    @UiThread
    @WebViewCompat.ExperimentalHeaderInterceptor
    public @NonNull HeaderInterceptorHandle addHeaderInterceptor(
            @NonNull RequestMatcher matcher, @NonNull HeaderInterceptor interceptor) {
        Runnable removeRunnable = mImpl.addHeaderInterceptor(
                matcher::serializeToBoundaryLayer, new HeaderInterceptorAdapter(interceptor));
        return new HeaderInterceptorHandle(removeRunnable);
    }

    /**
     * Adapter method for
     * {@link WebViewCompat#setDownloadHandler(WebView, Executor, DownloadHandler)}.
     */
    @UiThread
    @WebViewCompat.ExperimentalDownloadHandler
    public void setDownloadHandler(
            @NonNull Executor executor,
            @NonNull DownloadHandler handler) {
        mImpl.setDownloadHandler(executor,
                BoundaryInterfaceReflectionUtil.createInvocationHandlerFor(
                        new DownloadHandlerAdapter(handler)));
    }

    /**
     * Adapter method for {@link WebViewCompat#clearDownloadHandler(WebView)}.
     */
    @UiThread
    @WebViewCompat.ExperimentalDownloadHandler
    public void clearDownloadHandler() {
        mImpl.clearDownloadHandler();
    }

    /**
     * Adapter method for {@link WebViewCompat#setInset(WebView, int, int, int)}.
     */
    @UiThread
    @WebViewCompat.ExperimentalInset
    public void setInset(int type, int visualInset, int layoutInset) {
        mImpl.setInset(type, visualInset, layoutInset);
    }

}
