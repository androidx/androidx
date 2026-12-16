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

import android.webkit.WebSettings;

import androidx.webkit.BackForwardCacheSettings;
import androidx.webkit.UserAgentMetadata;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewMediaIntegrityApiStatusConfig;

import org.chromium.support_lib_boundary.WebSettingsBoundaryInterface;
import org.jspecify.annotations.NonNull;

/**
 * Adapter between WebSettingsCompat and
 * {@link org.chromium.support_lib_boundary.WebSettingsBoundaryInterface} (the
 * corresponding interface shared with the support library glue in the WebView APK).
 */
public class WebSettingsAdapter {
    private final WebSettingsBoundaryInterface mBoundaryInterface;

    public WebSettingsAdapter(@NonNull WebSettingsBoundaryInterface boundaryInterface) {
        mBoundaryInterface = boundaryInterface;
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#setOffscreenPreRaster}.
     */
    public void setOffscreenPreRaster(boolean enabled) {
        mBoundaryInterface.setOffscreenPreRaster(enabled);
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#getOffscreenPreRaster}.
     */
    public boolean getOffscreenPreRaster() {
        return mBoundaryInterface.getOffscreenPreRaster();
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#setSafeBrowsingEnabled}.
     */
    public void setSafeBrowsingEnabled(boolean enabled) {
        mBoundaryInterface.setSafeBrowsingEnabled(enabled);
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#getSafeBrowsingEnabled}.
     */
    public boolean getSafeBrowsingEnabled() {
        return mBoundaryInterface.getSafeBrowsingEnabled();
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#setDisabledActionModeMenuItems}.
     */
    public void setDisabledActionModeMenuItems(int menuItems) {
        mBoundaryInterface.setDisabledActionModeMenuItems(menuItems);
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#getDisabledActionModeMenuItems}.
     */
    public int getDisabledActionModeMenuItems() {
        return mBoundaryInterface.getDisabledActionModeMenuItems();
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#setForceDark}.
     */
    public void setForceDark(int forceDarkMode) {
        mBoundaryInterface.setForceDark(forceDarkMode);
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#getForceDark}.
     */
    public int getForceDark() {
        return mBoundaryInterface.getForceDark();
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#setForceDarkStrategy}.
     */
    public void setForceDarkStrategy(int forceDarkStrategy) {
        mBoundaryInterface.setForceDarkBehavior(forceDarkStrategy);
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#getForceDarkStrategy}.
     */
    public int getForceDarkStrategy() {
        return mBoundaryInterface.getForceDarkBehavior();
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#setAlgorithmicDarkeningAllowed}.
     */
    public void setAlgorithmicDarkeningAllowed(boolean allow) {
        mBoundaryInterface.setAlgorithmicDarkeningAllowed(allow);
    }

    /**
     * Adapter method for {@link androidx.webkit.WebSettingsCompat#isAlgorithmicDarkeningAllowed}.
     */
    public boolean isAlgorithmicDarkeningAllowed() {
        return mBoundaryInterface.isAlgorithmicDarkeningAllowed();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setEnterpriseAuthenticationAppLinkPolicyEnabled}.
     */
    public void setEnterpriseAuthenticationAppLinkPolicyEnabled(boolean enabled) {
        mBoundaryInterface.setEnterpriseAuthenticationAppLinkPolicyEnabled(enabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getEnterpriseAuthenticationAppLinkPolicyEnabled}.
     */
    public boolean getEnterpriseAuthenticationAppLinkPolicyEnabled() {
        return mBoundaryInterface.getEnterpriseAuthenticationAppLinkPolicyEnabled();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getUserAgentMetadata(WebSettings)}.
     */
    public @NonNull UserAgentMetadata getUserAgentMetadata() {
        return UserAgentMetadataInternal.getUserAgentMetadataFromMap(
                mBoundaryInterface.getUserAgentMetadataMap());
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setUserAgentMetadata(
     *WebSettings, UserAgentMetadata)}.
     */
    public void setUserAgentMetadata(@NonNull UserAgentMetadata uaMetadata) {
        mBoundaryInterface.setUserAgentMetadataFromMap(
                UserAgentMetadataInternal.convertUserAgentMetadataToMap(uaMetadata));
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getAttributionRegistrationBehavior(WebSettings)}
     */
    @SuppressWarnings("deprecation")
    public int getAttributionRegistrationBehavior() {
        return mBoundaryInterface.getAttributionBehavior();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setAttributionRegistrationBehavior(WebSettings, int)}
     */
    @SuppressWarnings("deprecation")
    public void setAttributionRegistrationBehavior(int behavior) {
        mBoundaryInterface.setAttributionBehavior(behavior);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setWebViewMediaIntegrityApiStatus(WebSettings, WebViewMediaIntegrityApiStatusConfig)}
     */
    public void setWebViewMediaIntegrityApiStatus(
            @NonNull WebViewMediaIntegrityApiStatusConfig permissionConfig) {
        mBoundaryInterface.setWebViewMediaIntegrityApiStatus(permissionConfig.getDefaultStatus(),
                permissionConfig.getOverrideRules());
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getWebViewMediaIntegrityApiStatus(WebSettings)}
     */
    public @NonNull WebViewMediaIntegrityApiStatusConfig getWebViewMediaIntegrityApiStatus() {
        return new WebViewMediaIntegrityApiStatusConfig
                .Builder(mBoundaryInterface.getWebViewMediaIntegrityApiDefaultStatus())
                .setOverrideRules(mBoundaryInterface.getWebViewMediaIntegrityApiOverrideRules())
                .build();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setWebAuthenticationSupport(WebSettings, int)}
     */
    public void setWebAuthenticationSupport(int support) {
        mBoundaryInterface.setWebauthnSupport(support);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getWebAuthenticationSupport(WebSettings)}
     */
    public int getWebAuthenticationSupport() {
        return mBoundaryInterface.getWebauthnSupport();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setSpeculativeLoadingStatus(WebSettings, int)}
     */
    public void setSpeculativeLoadingStatus(int speculativeLoadingStatus) {
        mBoundaryInterface.setSpeculativeLoadingStatus(speculativeLoadingStatus);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getSpeculativeLoadingStatus(WebSettings)}
     */
    public int getSpeculativeLoadingStatus() {
        return mBoundaryInterface.getSpeculativeLoadingStatus();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setBackForwardCacheEnabled(WebSettings, boolean)}
     */
    public void setBackForwardCacheEnabled(boolean backForwardCacheEnabled) {
        mBoundaryInterface.setBackForwardCacheEnabled(backForwardCacheEnabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getBackForwardCacheEnabled(WebSettings)}
     */
    public boolean getBackForwardCacheEnabled() {
        return mBoundaryInterface.getBackForwardCacheEnabled();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setPaymentRequestEnabled(WebSettings, boolean)}
     */
    public void setPaymentRequestEnabled(boolean enabled) {
        mBoundaryInterface.setPaymentRequestEnabled(enabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getPaymentRequestEnabled(WebSettings)}
     */
    public boolean getPaymentRequestEnabled() {
        return mBoundaryInterface.getPaymentRequestEnabled();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setHasEnrolledInstrumentEnabled(WebSettings, boolean)}
     */
    public void setHasEnrolledInstrumentEnabled(boolean enabled) {
        mBoundaryInterface.setHasEnrolledInstrumentEnabled(enabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getHasEnrolledInstrumentEnabled(WebSettings)}
     */
    public boolean getHasEnrolledInstrumentEnabled() {
        return mBoundaryInterface.getHasEnrolledInstrumentEnabled();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setCookiesIncludedInShouldInterceptRequest(WebSettings, boolean)}
     */
    public void setCookieAccessForShouldInterceptRequestEnabled(boolean enabled) {
        mBoundaryInterface.setIncludeCookiesOnIntercept(enabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#areCookiesIncludedInShouldInterceptRequest(WebSettings)}
     */
    public boolean getCookieAccessForShouldInterceptRequestEnabled() {
        return mBoundaryInterface.getIncludeCookiesOnIntercept();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setHyperlinkContextMenuItems(WebSettings, int)}
     */
    public void setHyperlinkContextMenuItems(int hyperlinkMenuItems) {
        mBoundaryInterface.setHyperlinkContextMenuItems(hyperlinkMenuItems);
    }

    /**
     * Adapter method for {@link BackForwardCacheSettings#getTimeoutSeconds()}
     */
    @WebSettingsCompat.ExperimentalBackForwardCacheSettings
    public long getBackForwardCacheTimeoutSeconds() {
        return mBoundaryInterface.getBackForwardCacheSettingsTimeout();
    }

    /**
     * Adapter method for {@link BackForwardCacheSettings#getMaxPagesInCache()}
     */
    @WebSettingsCompat.ExperimentalBackForwardCacheSettings
    public int getBackForwardCacheMaxPagesInCache() {
        return mBoundaryInterface.getBackForwardCacheSettingsMaxPagesInCache();
    }

    /**
     * Adapter method for {@link BackForwardCacheSettings#setTimeoutSeconds(long)}
     */
    @WebSettingsCompat.ExperimentalBackForwardCacheSettings
    public void setBackForwardCacheTimeoutSeconds(long timeout) {
        mBoundaryInterface.setBackForwardCacheSettingsTimeout(timeout);
    }

    /**
     * Adapter method for {@link BackForwardCacheSettings#setMaxPagesInCache(int)}
     */
    @WebSettingsCompat.ExperimentalBackForwardCacheSettings
    public void setBackForwardCacheMaxPagesInCache(int maxPages) {
        mBoundaryInterface.setBackForwardCacheSettingsMaxPagesInCache(maxPages);
    }

    /**
     * Adapter method for {@link BackForwardCacheSettings#isKeepForwardEntriesEnabled()}
     */
    @WebSettingsCompat.ExperimentalBackForwardCacheSettings
    public boolean getBackForwardCacheKeepForwardEntries() {
        return mBoundaryInterface.getBackForwardCacheSettingsKeepForwardEntries();
    }

    /**
     * Adapter method for {@link BackForwardCacheSettings#setKeepForwardEntriesEnabled(boolean)}
     */
    @WebSettingsCompat.ExperimentalBackForwardCacheSettings
    public void setBackForwardCacheKeepForwardEntries(boolean keepForwardEntries) {
        mBoundaryInterface.setBackForwardCacheSettingsKeepForwardEntries(keepForwardEntries);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setDownloadFaviconsEnabled(WebSettings, boolean)}
     */
    public void setDownloadFaviconsEnabled(boolean enabled) {
        mBoundaryInterface.setDownloadFaviconsEnabled(enabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#getDownloadFaviconsEnabled(WebSettings)}
     */
    public boolean getDownloadFaviconsEnabled() {
        return mBoundaryInterface.getDownloadFaviconsEnabled();
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#setWebSearchHandledByApp(WebSettings, boolean)}
     */
    public void setWebSearchHandledByApp(boolean enabled) {
        mBoundaryInterface.setWebSearchHandledByApp(enabled);
    }

    /**
     * Adapter method for
     * {@link androidx.webkit.WebSettingsCompat#isWebSearchHandledByApp(WebSettings)}
     */
    public boolean isWebSearchHandledByApp() {
        return mBoundaryInterface.isWebSearchHandledByApp();
    }
}
