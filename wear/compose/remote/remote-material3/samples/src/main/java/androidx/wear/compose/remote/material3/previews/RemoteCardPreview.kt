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

package androidx.wear.compose.remote.material3.previews

import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.createNamedRemoteImageBitmap
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.tooling.preview.RemoteContentPreview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.wear.compose.remote.material3.RemoteCard
import androidx.wear.compose.remote.material3.RemoteCardDefaults
import androidx.wear.compose.remote.material3.RemoteOutlinedCard
import androidx.wear.compose.remote.material3.RemoteText
import androidx.wear.compose.remote.material3.previews.utils.ProfilePreviewParameterProvider
import androidx.wear.compose.remote.material3.previews.utils.createImage
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices

@WearPreviewDevices
@Composable
fun RemoteCardPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteCardDefault() } }

@WearPreviewDevices
@Composable
fun RemoteCardOutlinePreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteCardOutline() } }

@WearPreviewDevices
@Composable
fun RemoteCardWithImagePreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteCardWithImage() } }

@WearPreviewDevices
@Composable
fun RemoteCardWithImageAndBorderPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteCardWithImageAndBorder() } }

@Composable
@RemoteComposable
fun RemoteCardDefault() {
    RemoteCard(onClick = RemoteAction.None) { RemoteText("This is a basic card".rs) }
}

@Composable
@RemoteComposable
fun RemoteCardOutline() {
    RemoteOutlinedCard(onClick = RemoteAction.None) { RemoteText("Outlined variation".rs) }
}

@Composable
@RemoteComposable
fun RemoteCardWithImage() {
    val backgroundImage = remember {
        RemoteImageBitmap.createNamedRemoteImageBitmap(
            name = "backgroundImage",
            defaultValue = createImage(200, 200).asImageBitmap(),
        )
    }
    val containerPainter = RemoteCardDefaults.containerPainter(backgroundImage)
    RemoteCard(onClick = RemoteAction.None, containerPainter = containerPainter) {
        RemoteText("Card with image".rs)
    }
}

@Composable
@RemoteComposable
fun RemoteCardWithImageAndBorder() {
    val backgroundImage = remember {
        RemoteImageBitmap.createNamedRemoteImageBitmap(
            name = "backgroundImage",
            defaultValue = createImage(200, 200).asImageBitmap(),
        )
    }
    val containerPainter = RemoteCardDefaults.containerPainter(backgroundImage)
    RemoteCard(
        onClick = RemoteAction.None,
        containerPainter = containerPainter,
        border = RemoteCardDefaults.outlinedCardBorder(),
    ) {
        RemoteText("Card with image and border".rs)
    }
}

@Composable
@RemoteComposable
private fun Container(
    modifier: RemoteModifier = RemoteModifier.fillMaxSize().padding(16.rdp),
    content: @Composable @RemoteComposable () -> Unit,
) {
    RemoteBox(modifier, contentAlignment = RemoteAlignment.Center, content = { content() })
}
