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

package androidx.webkit;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

import androidx.annotation.IntDef;
import androidx.annotation.RestrictTo;
import androidx.annotation.UiThread;

import org.chromium.support_lib_boundary.WebChromeClientBoundaryInterface;
import org.chromium.support_lib_boundary.util.Features;
import org.jspecify.annotations.NonNull;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Compatibility version of {@link android.webkit.WebChromeClient}.
 */
@SuppressWarnings("HiddenSuperclass")
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WebChromeClientCompat extends WebChromeClient implements
        WebChromeClientBoundaryInterface {
    private static final String[] sSupportedFeatures = new String[] {
        Features.THEME_COLOR_CALLBACK + Features.DEV_SUFFIX,
        Features.SCREEN_ORIENTATION_LOCK + Features.DEV_SUFFIX,
    };

    /**
     * Lock to the primary portrait orientation (W3C {@code "portrait-primary"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_PORTRAIT}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_PORTRAIT_PRIMARY =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_PORTRAIT_PRIMARY;

    /**
     * Lock to the secondary portrait orientation (W3C {@code "portrait-secondary"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_REVERSE_PORTRAIT}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_PORTRAIT_SECONDARY =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_PORTRAIT_SECONDARY;

    /**
     * Lock to the primary landscape orientation (W3C {@code "landscape-primary"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_LANDSCAPE}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_LANDSCAPE_PRIMARY =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_LANDSCAPE_PRIMARY;

    /**
     * Lock to the secondary landscape orientation (W3C {@code "landscape-secondary"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_REVERSE_LANDSCAPE}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_LANDSCAPE_SECONDARY =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_LANDSCAPE_SECONDARY;

    /**
     * Lock to either portrait orientation (W3C {@code "portrait"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_SENSOR_PORTRAIT}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_PORTRAIT =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_PORTRAIT;

    /**
     * Lock to either landscape orientation (W3C {@code "landscape"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_SENSOR_LANDSCAPE}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_LANDSCAPE =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_LANDSCAPE;

    /**
     * Allow any orientation (W3C {@code "any"}).
     * Typically maps to {@link ActivityInfo#SCREEN_ORIENTATION_FULL_USER}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final int SCREEN_ORIENTATION_LOCK_ANY =
            WebChromeClientBoundaryInterface.SCREEN_ORIENTATION_LOCK_ANY;

    /**
     * Valid orientation lock values passed to {@link #onRequestScreenOrientationLock}.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @IntDef({
        SCREEN_ORIENTATION_LOCK_PORTRAIT_PRIMARY,
        SCREEN_ORIENTATION_LOCK_PORTRAIT_SECONDARY,
        SCREEN_ORIENTATION_LOCK_LANDSCAPE_PRIMARY,
        SCREEN_ORIENTATION_LOCK_LANDSCAPE_SECONDARY,
        SCREEN_ORIENTATION_LOCK_PORTRAIT,
        SCREEN_ORIENTATION_LOCK_LANDSCAPE,
        SCREEN_ORIENTATION_LOCK_ANY,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ScreenOrientationLock {}

    /**
     * Returns the list of features this client supports. This feature list should always be a
     * subset of the Features declared in WebViewFeature.
     *
     */
    @Override
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public final String @NonNull [] getSupportedFeatures() {
        return sSupportedFeatures;
    }

    /**
     * Notify the host application of a new theme color for the current page.
     *
     * <p>The theme color of a web page is specified using a {@code meta} tag
     * with {@code name="theme-color"} and the {@code content} attribute set to
     * a CSS color value. See <a
     * href="https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/meta/name/theme-color">
     * MDN theme-color docs</a> for more information.
     *
     * <p>This callback is only called for the main frame document.
     *
     * <p>This method is called only if {@link WebViewFeature#THEME_COLOR_CALLBACK} is supported.
     * You can check whether that flag is supported using {@link
     * WebViewFeature#isFeatureSupported(String)}.
     *
     * @param view The WebView that initiated the callback.
     * @param color A Color containing the new theme color of the document, or
     * {@link android.graphics.Color#TRANSPARENT} if there is no declared theme
     * color.
     */
    @Override
    @UiThread
    public void onReceivedThemeColor(@NonNull WebView view, @NonNull Color color) {}

    /**
     * Called when web content requests a screen orientation lock via
     * {@code screen.orientation.lock()}.
     *
     * <p>This callback is only invoked while the {@link WebView} is in fullscreen mode,
     * and only if {@link WebViewFeature#isFeatureSupported(String)} returns {@code true}
     * for {@link WebViewFeature#SCREEN_ORIENTATION_LOCK}.
     *
     * <p>Apps should respect user and accessibility preferences when deciding whether to
     * honor a lock request—for example, returning {@code false} when system auto-rotate is
     * disabled, on large screens or foldables, or in multi-window configurations where
     * Android ignores {@link Activity#setRequestedOrientation}.
     *
     * <p>If this method returns {@code true} and the orientation does not change to match
     * {@code requestedOrientation}, the JavaScript {@code Promise} will remain pending
     * until it is canceled when the page unlocks orientation, requests a new lock, exits
     * fullscreen, or navigates away.
     *
     * @param view The {@link WebView} requesting the lock.
     * @param requestedOrientation One of the {@code SCREEN_ORIENTATION_LOCK_*} constants
     *     ({@code "natural"} is pre-resolved by Chromium).
     * @return {@code true} if the host app accepted and applied the orientation lock;
     *     {@code false} to reject the JS Promise with {@code NotSupportedError}.
     *     Default implementation returns {@code false}.
     */
    @Override
    @UiThread
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public boolean onRequestScreenOrientationLock(
            @NonNull WebView view,
            @ScreenOrientationLock int requestedOrientation) {
        return false;
    }

    /**
     * Called when web content unlocks orientation via {@code screen.orientation.unlock()},
     * exits fullscreen, or navigates away.
     *
     * <p>This callback is only invoked when an orientation lock is currently active (i.e. a
     * prior {@link #onRequestScreenOrientationLock} call returned {@code true}), not on every
     * fullscreen exit or navigation.
     *
     * <p>This callback is only invoked if
     * {@link WebViewFeature#isFeatureSupported(String)} returns {@code true} for
     * {@link WebViewFeature#SCREEN_ORIENTATION_LOCK}.
     *
     * @param view The {@link WebView} requesting the unlock.
     */
    @Override
    @UiThread
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public void onRequestScreenOrientationUnlock(@NonNull WebView view) {}
}
