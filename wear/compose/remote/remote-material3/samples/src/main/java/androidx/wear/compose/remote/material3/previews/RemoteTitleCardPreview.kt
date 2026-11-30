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
import androidx.wear.compose.remote.material3.RemoteCardDefaults
import androidx.wear.compose.remote.material3.RemoteText
import androidx.wear.compose.remote.material3.RemoteTitleCard
import androidx.wear.compose.remote.material3.previews.utils.ProfilePreviewParameterProvider
import androidx.wear.compose.remote.material3.previews.utils.createImage
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices

@WearPreviewDevices
@Composable
fun RemoteTitleCardPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteTitleCardDefault() } }

@WearPreviewDevices
@Composable
fun RemoteTitleCardWithTitleSubtitlePreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteTitleCardWithTitleSubtitle() } }

@WearPreviewDevices
@Composable
fun RemoteTitleCardWithTitleTimePreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteTitleCardWithTitleTime() } }

@WearPreviewDevices
@Composable
fun RemoteTitleCardWithBorderPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteTitleCardWithBorder() } }

@WearPreviewDevices
@Composable
fun RemoteTitleCardWithImagePreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteTitleCardWithImage() } }

@Composable
@RemoteComposable
fun RemoteTitleCardDefault() {
    RemoteTitleCard(
        onClick = RemoteAction.None,
        title = { RemoteText("Card Title".rs) },
        time = { RemoteText("now".rs) },
        subtitle = { RemoteText("Card Subtitle".rs) },
    ) {
        RemoteText("This is a sample Title Card.".rs)
    }
}

@Composable
@RemoteComposable
fun RemoteTitleCardWithTitleSubtitle() {
    RemoteTitleCard(
        onClick = RemoteAction.None,
        title = { RemoteText("Card Title".rs) },
        subtitle = { RemoteText("Card Subtitle".rs) },
    )
}

@Composable
@RemoteComposable
fun RemoteTitleCardWithTitleTime() {
    RemoteTitleCard(
        onClick = RemoteAction.None,
        title = { RemoteText("Card Title".rs) },
        time = { RemoteText("now".rs) },
    )
}

@Composable
@RemoteComposable
fun RemoteTitleCardWithTwoLineTitle() {
    RemoteTitleCard(
        onClick = RemoteAction.None,
        title = { RemoteText("First Line Title\nSecond Line Title".rs) },
        time = { RemoteText("now".rs) },
        subtitle = { RemoteText("Card Subtitle".rs) },
    ) {
        RemoteText("This is a sample Title Card.".rs)
    }
}

@Composable
@RemoteComposable
fun RemoteTitleCardWithImage() {
    val backgroundImage = remember {
        RemoteImageBitmap.createNamedRemoteImageBitmap(
            name = "backgroundImage",
            defaultValue = createImage(200, 200).asImageBitmap(),
        )
    }
    val containerPainter = RemoteCardDefaults.containerPainter(backgroundImage)
    RemoteTitleCard(
        onClick = RemoteAction.None,
        containerPainter = containerPainter,
        title = { RemoteText("Card Title".rs) },
        time = { RemoteText("now".rs) },
        subtitle = { RemoteText("Card Subtitle".rs) },
    ) {
        RemoteText("This is a sample Title Card with image.".rs)
    }
}

@Composable
@RemoteComposable
fun RemoteTitleCardWithBorder() {
    RemoteTitleCard(
        onClick = RemoteAction.None,
        title = { RemoteText("Card Title".rs) },
        time = { RemoteText("now".rs) },
        subtitle = { RemoteText("Card Subtitle".rs) },
        border = RemoteCardDefaults.outlinedCardBorder(),
    ) {
        RemoteText("This is a sample Title Card with border.".rs)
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
