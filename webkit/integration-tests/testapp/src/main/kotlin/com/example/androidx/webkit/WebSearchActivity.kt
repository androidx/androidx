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

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.webkit.WebView
import android.widget.CheckBox
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * Demonstration of the [WebSettingsCompat.setWebSearchHandledByApp] API. When enabled, the "Web
 * search" item in the text selection menu opens [WebSearchResultActivity] in this app. Disabling
 * that activity shows that the item is hidden when this app can't handle the search.
 */
class WebSearchActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_web_search)
        setTitle(R.string.web_search_activity_title)
        setUpDemoAppActivity()

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_SEARCH_HANDLED_BY_APP)) {
            showMessage(R.string.webkit_api_not_available)
            return
        }

        val webView = findViewById<WebView>(R.id.web_search_webview)
        val checkBox = findViewById<CheckBox>(R.id.web_search_handled_by_app_checkbox)

        checkBox.isChecked = WebSettingsCompat.isWebSearchHandledByApp(webView.settings)
        checkBox.setOnCheckedChangeListener { _, isChecked ->
            WebSettingsCompat.setWebSearchHandledByApp(webView.settings, isChecked)
        }

        val handler = ComponentName(this, WebSearchResultActivity::class.java)
        val handlerCheckBox = findViewById<CheckBox>(R.id.web_search_handler_enabled_checkbox)
        handlerCheckBox.isChecked =
            packageManager.getComponentEnabledSetting(handler) !=
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        handlerCheckBox.setOnCheckedChangeListener { _, isChecked ->
            packageManager.setComponentEnabledSetting(
                handler,
                if (isChecked) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }

        webView.loadData(SEARCH_PAGE, "text/html", null)
    }

    private companion object {
        const val SEARCH_PAGE = "<p style=\"font-size:24px\">Android WebView</p>"
    }
}
