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

package androidx.web.compose.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.web.WebFeature
import androidx.web.compose.WebSurface
import androidx.web.compose.WebViewBridge
import androidx.web.compose.retainWebContent

@Sampled
@Composable
fun WebSurfaceSample() {
    if (
        WebFeature.isFeatureSupported(WebFeature.WEB_CONTENT) &&
            WebFeature.isFeatureSupported(WebFeature.WEB_SURFACE)
    ) {
        val webContent = retainWebContent()
        WebSurface(
            content = webContent,
            bridgeFactory = { context ->
                WebViewBridge(context).apply {
                    if (url == null) {
                        loadUrl("https://www.example.com")
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
