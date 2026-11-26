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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlin.math.abs
import kotlin.math.roundToInt

/** Demonstrates [WebViewCompat.setInset] with a collapsible top bar. */
@OptIn(WebViewCompat.ExperimentalInset::class)
class InsetActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var bar: View
    private lateinit var urlInput: EditText
    private lateinit var hideButton: TextView
    private lateinit var showButton: TextView
    private lateinit var statusView: TextView

    private var barHeight = 0
    private var inset = 0
    private var layoutInset = 0
    private var targetInset = 0
    private var animator: ValueAnimator? = null

    private var scrolledSinceRest = 0
    private var scrollThreshold = 0
    private var ignoreScrollUntil = 0L

    private var touching = false
    private var lastTouchY = 0f
    private var dragDirection = 0
    private var lastUserScroll = 0L

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_inset)
        setTitle(R.string.inset_activity_title)
        setUpDemoAppActivity()

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.INSET_EXPERIMENTAL_V1)) {
            showMessage(R.string.webkit_api_not_available)
            return
        }

        webView = findViewById(R.id.inset_webview)
        bar = findViewById(R.id.inset_bar)
        urlInput = findViewById(R.id.inset_url)
        hideButton = findViewById(R.id.inset_hide_button)
        showButton = findViewById(R.id.inset_show_button)
        statusView = findViewById(R.id.inset_status)

        barHeight = bar.layoutParams.height
        inset = barHeight
        layoutInset = barHeight
        targetInset = barHeight
        scrollThreshold = (SCROLL_THRESHOLD_DP * resources.displayMetrics.density).roundToInt()

        val assetLoader =
            WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
                .build()
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
        }
        webView.webViewClient =
            object : AssetLoaderWebViewClient(assetLoader) {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    urlInput.setText(url.orEmpty())
                    animateBarTo(barHeight)
                }
            }

        updateInset()

        webView.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            onPageScrolled(scrollY, scrollY - oldScrollY)
        }
        hideButton.setOnClickListener { animateBarTo(0) }
        showButton.setOnClickListener { animateBarTo(barHeight) }
        urlInput.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_NULL) {
                var target = v.text.toString().trim()
                if (target.isNotEmpty()) {
                    if (!target.contains("://")) {
                        target = "https://$target"
                    }
                    webView.loadUrl(target)
                }
                getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(v.windowToken, 0)
                webView.requestFocus()
                true
            } else {
                false
            }
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )

        updateStatus()
        webView.loadUrl(intent.dataString ?: START_URL)
    }

    override fun onDestroy() {
        val running = animator
        animator = null
        running?.cancel()
        super.onDestroy()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                lastTouchY = event.y
                dragDirection = 0
            }
            MotionEvent.ACTION_MOVE -> {
                val moveY = event.y - lastTouchY
                if (abs(moveY) >= 1f) {
                    dragDirection = if (moveY < 0) 1 else -1
                    lastTouchY = event.y
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                if (dragDirection != 0) lastUserScroll = SystemClock.uptimeMillis()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun onPageScrolled(scrollY: Int, dy: Int) {
        val now = SystemClock.uptimeMillis()
        // Ignore script scrolls and compositor counter-scrolls while the bar moves.
        if (animator != null || now < ignoreScrollUntil) return
        val scrolledByUser =
            touching || (dragDirection != 0 && now - lastUserScroll < USER_SCROLL_GAP_MS)
        if (!scrolledByUser || urlInput.hasFocus() || dy == 0) return
        if (dragDirection != 0 && (dy > 0) != (dragDirection > 0)) return
        lastUserScroll = now

        if (scrollY == 0) {
            animateBarTo(barHeight)
            return
        }
        val sameDirection = (dy > 0) == (scrolledSinceRest > 0)
        scrolledSinceRest = if (sameDirection) scrolledSinceRest + dy else dy
        if (scrolledSinceRest > scrollThreshold) {
            animateBarTo(0)
        } else if (scrolledSinceRest < -scrollThreshold) {
            animateBarTo(barHeight)
        }
    }

    private fun animateBarTo(target: Int) {
        if (target == targetInset) return
        targetInset = target
        if (target > 0) showButton.visibility = View.GONE

        animator?.cancel()
        val newAnimator = ValueAnimator.ofInt(inset, target)
        newAnimator.duration = ANIMATION_MS
        newAnimator.addUpdateListener { moveBarTo(it.animatedValue as Int) }
        newAnimator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator !== animation) return
                    animator = null
                    scrolledSinceRest = 0
                    ignoreScrollUntil = SystemClock.uptimeMillis() + SCROLL_SETTLE_MS
                    // Only re-layout once the bar comes to rest.
                    if (inset == targetInset) {
                        layoutInset = inset
                        updateInset()
                    }
                }
            }
        )
        animator = newAnimator
        newAnimator.start()
    }

    private fun moveBarTo(newInset: Int) {
        inset = newInset
        bar.translationY = (newInset - barHeight).toFloat()
        showButton.visibility = if (newInset == 0) View.VISIBLE else View.GONE
        updateInset()
    }

    private fun updateInset() {
        WebViewCompat.setInset(webView, WebViewCompat.INSET_TYPE_TOP, inset, layoutInset)
        updateStatus()
    }

    private fun updateStatus() {
        statusView.text = getString(R.string.inset_status_format, inset, layoutInset)
    }

    companion object {
        private const val SCROLL_THRESHOLD_DP = 24
        private const val ANIMATION_MS = 200L
        private const val SCROLL_SETTLE_MS = 400L
        private const val USER_SCROLL_GAP_MS = 300L
        private const val START_URL =
            "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/www/inset_demo.html"
    }
}
