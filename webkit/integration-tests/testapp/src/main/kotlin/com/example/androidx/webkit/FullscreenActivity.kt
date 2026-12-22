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

package com.example.androidx.webkit

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebChromeClientCompat

/** An Activity to demonstrate how to properly display fullscreen web content with WebView. */
class FullscreenActivity : AppCompatActivity() {

    private lateinit var fullScreenClient: FullScreenWebChromeClient

    /**
     * An example [WebChromeClientCompat] implementation which supports showing web content in
     * fullscreen and honoring screen orientation lock requests.
     */
    private class FullScreenWebChromeClient(private val activity: Activity) :
        WebChromeClientCompat() {

        private val window = activity.window

        // Store the View passed from onShowCustomView in a member variable, because we need to
        // access this again during onHideCustomView().
        var fullScreenView: View? = null

        // Optional: store the CustomViewCallback in a member variable in case the app needs to
        // force WebView to exit fullscreen mode.
        var customViewCallback: CustomViewCallback? = null

        // Previous Activity requestedOrientation to restore when the web content unlocks.
        var savedOrientation: Int? = null

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            // At this point, the WebView is no longer drawing the content. We should cover it up
            // with the new View.
            fullScreenView = view
            customViewCallback = callback
            addDeprecatedFullScreenFlag()
            window.addContentView(
                fullScreenView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        @Suppress("DEPRECATION")
        private fun addDeprecatedFullScreenFlag() {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }

        @Suppress("DEPRECATION")
        private fun clearDeprecatedFullScreenFlag() {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }

        override fun onHideCustomView() {
            // At this point, mFullScreenView is no longer drawing content. Remove this from the
            // layout to show the underlying WebView, and remove the reference to the View so it can
            // be GC'ed.
            clearDeprecatedFullScreenFlag()
            (fullScreenView?.parent as? ViewGroup)?.removeView(fullScreenView)
            fullScreenView = null
            customViewCallback = null
        }

        override fun onRequestScreenOrientationLock(
            view: WebView,
            requestedOrientation: Int,
        ): Boolean {
            if (activity.isInMultiWindowMode) {
                return false
            }

            val activityOrientation =
                when (requestedOrientation) {
                    SCREEN_ORIENTATION_LOCK_PORTRAIT_PRIMARY ->
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    SCREEN_ORIENTATION_LOCK_PORTRAIT_SECONDARY ->
                        ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
                    SCREEN_ORIENTATION_LOCK_LANDSCAPE_PRIMARY ->
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    SCREEN_ORIENTATION_LOCK_LANDSCAPE_SECONDARY ->
                        ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                    SCREEN_ORIENTATION_LOCK_PORTRAIT ->
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    SCREEN_ORIENTATION_LOCK_LANDSCAPE ->
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    SCREEN_ORIENTATION_LOCK_ANY -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                    else -> return false
                }

            val hadLock = savedOrientation != null
            if (!hadLock) {
                savedOrientation = activity.requestedOrientation
            }
            return try {
                activity.requestedOrientation = activityOrientation
                true
            } catch (_: IllegalStateException) {
                if (!hadLock) {
                    savedOrientation = null
                }
                false
            }
        }

        override fun onRequestScreenOrientationUnlock(view: WebView) {
            savedOrientation?.let { prior ->
                savedOrientation = null
                activity.requestedOrientation = prior
            }
        }

        /* package */
        fun exitFullScreen(): Unit? = customViewCallback?.onCustomViewHidden()

        /* package */
        fun isFullScreenMode(): Boolean = fullScreenView != null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Restore any orientation locked prior to an Activity recreation, since onCreate loads a
        // fresh WebView that is no longer in fullscreen.
        if (savedInstanceState?.containsKey(KEY_SAVED_ORIENTATION) == true) {
            requestedOrientation = savedInstanceState.getInt(KEY_SAVED_ORIENTATION)
        }

        setContentView(R.layout.activity_fullscreen)
        setTitle(R.string.fullscreen_activity_title)
        setUpDemoAppActivity()

        fullScreenClient = FullScreenWebChromeClient(this)
        val webView =
            findViewById<WebView>(R.id.webview_supports_fullscreen).apply {
                settings.javaScriptEnabled = true
                webChromeClient = fullScreenClient
                webViewClient = WebViewClient()
                loadUrl(EXAMPLE_SITE)
            }

        this@FullscreenActivity.onBackPressedDispatcher.addCallback(
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        fullScreenClient.isFullScreenMode() -> fullScreenClient.exitFullScreen()
                        webView.canGoBack() -> webView.goBack()
                        else -> {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            }
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        fullScreenClient.savedOrientation?.let {
            outState.putInt(KEY_SAVED_ORIENTATION, it)
        }
    }

    companion object {
        // Use YouTube as an example website, but any site with a video player should suffice to
        // demonstrate fullscreen usage.
        private const val EXAMPLE_SITE = "https://youtube.com/"
        private const val KEY_SAVED_ORIENTATION = "saved_orientation"
    }
}
