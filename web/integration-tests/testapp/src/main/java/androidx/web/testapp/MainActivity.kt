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

package androidx.web.testapp

import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebChromeClient.CustomViewCallback
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.Button
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Scaffold
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.web.WebContent
import androidx.web.WebFeature
import androidx.web.compose.WebSurface
import androidx.web.compose.WebViewBridge
import androidx.web.compose.retainWebContent

private const val INITIAL_URL = "https://www.google.com"

/**
 * The primary Compose-based Activity demonstrating [WebContent] and [WebSurface] usage. Showcases
 * presenting [WebContent] within Compose via [WebSurface] and retaining [WebContent] instances.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppContent() }
    }
}

@Composable
fun AppContent() {
    if (
        !WebFeature.isFeatureSupported(WebFeature.WEB_CONTENT) ||
            !WebFeature.isFeatureSupported(WebFeature.WEB_SURFACE)
    ) {
        Text("WebContent or WebSurface feature is not supported on this device.")
        return
    }

    val webContent = retainWebContent(initialUrl = INITIAL_URL)

    val urlInputState = rememberTextFieldState(INITIAL_URL)
    var pendingUrl by retain { mutableStateOf<String?>(null) }
    var showWebView by rememberSaveable { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf<Pair<View, CustomViewCallback>?>(null) }

    val shownFullscreen = fullscreen
    if (shownFullscreen != null) {
        BackHandler { shownFullscreen.second.onCustomViewHidden() }
        AndroidView(factory = { shownFullscreen.first }, modifier = Modifier.fillMaxSize())
        return
    }

    Scaffold(
        topBar = {
            Column(Modifier.padding(8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        state = urlInputState,
                        modifier = Modifier.weight(1f),
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    Button(
                        onClick = { pendingUrl = urlInputState.text.toString() },
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text("Go")
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    Button(onClick = { showWebView = !showWebView }) {
                        Text(
                            if (showWebView) "Hide WebSurface (Leave Composition)"
                            else "Show WebSurface (Enter Composition)"
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        if (showWebView) {
            WebSurface(
                content = webContent,
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                bridgeFactory = { context ->
                    WebViewBridge(context).apply {
                        settings.javaScriptEnabled = true
                        webViewClient = WebViewClient()
                        webChromeClient =
                            object : WebChromeClient() {
                                override fun onShowCustomView(
                                    view: View,
                                    callback: CustomViewCallback,
                                ) {
                                    fullscreen = view to callback
                                }

                                override fun onHideCustomView() {
                                    fullscreen = null
                                }
                            }
                    }
                },
                bridgeUpdate = { bridge ->
                    pendingUrl?.let { url ->
                        bridge.loadUrl(url)
                        pendingUrl = null
                    }
                },
            )
        }
    }
}
