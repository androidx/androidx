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

package androidx.compose.remote.testing.samples

import android.content.Context
import androidx.annotation.Sampled
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.testing.captureRootToImage
import androidx.compose.remote.testing.runRemoteDocumentComposeUiTest
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider

@Sampled
fun RunRemoteDocumentComposeUiTestSample() = runRemoteDocumentComposeUiTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val document =
        captureSingleRemoteDocument(context = context) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
        }

    setContent(document = document.bytes) { content ->
        Box(modifier = Modifier.size(100.dp)) { content() }
    }

    val screenshot = captureRootToImage()
    check(screenshot.width > 0 && screenshot.height > 0) {
        "Expected a non-empty captured screenshot"
    }
}

@Sampled
fun RemoteDocumentComposeUiTestPlayComposableWrapperSample() = runRemoteDocumentComposeUiTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val document =
        captureSingleRemoteDocument(context = context) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
        }

    setContent(
        document = document.bytes,
        playComposableWrapper = { content ->
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(modifier = Modifier.size(100.dp).background(Color.White)) { content() }
            }
        },
    )

    val screenshot = captureRootToImage()
    check(screenshot.width > 0 && screenshot.height > 0) {
        "Expected a non-empty captured screenshot"
    }
}

@Sampled
fun RemoteDocumentComposeUiTestSetUpPlayerSample() = runRemoteDocumentComposeUiTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val document =
        captureSingleRemoteDocument(context = context) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
        }

    setUpPlayer(
        decorator = { content ->
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(modifier = Modifier.size(100.dp).background(Color.White)) { content() }
            }
        }
    )
    setContent(document.bytes)

    val screenshot = captureRootToImage()
    check(screenshot.width > 0 && screenshot.height > 0) {
        "Expected a non-empty captured screenshot"
    }
}
