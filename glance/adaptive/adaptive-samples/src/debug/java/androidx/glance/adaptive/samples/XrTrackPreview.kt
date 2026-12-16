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

package androidx.glance.adaptive.samples

import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.tooling.preview.RemotePreviewWrapper
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.track.xr.XrTrackSelector
import androidx.glance.adaptive.appwidget.templates.track.xr.XrTrackTemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize

@Preview(name = "XR Track - Compact", widthDp = 444, heightDp = 120)
// TODO(b/590734152): Switch from RemotePreviewWrapper (RemoteProfile.AndroidX) to an XR-specific
//  profile/wrapper once the XR Glasses RemoteCompose profile is finalized.
@PreviewWrapper(RemotePreviewWrapper::class)
@RemoteComposable
@Composable
private fun XrTrackCompactPreview() {
    XrTrackPreviewFrame(widthDp = 420, heightDp = 96)
}

@Preview(name = "XR Track - Expanded", widthDp = 444, heightDp = 160)
// TODO(b/590734152): Switch from RemotePreviewWrapper (RemoteProfile.AndroidX) to an XR-specific
//  profile/wrapper once the XR Glasses RemoteCompose profile is finalized.
@PreviewWrapper(RemotePreviewWrapper::class)
@RemoteComposable
@Composable
private fun XrTrackExpandedPreview() {
    XrTrackPreviewFrame(widthDp = 420, heightDp = 136)
}

@RemoteComposable
@Composable
private fun XrTrackPreviewFrame(widthDp: Int, heightDp: Int) {
    val template = TrackSample.SampleData
    val surface = AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(widthDp, heightDp))
    val archetype = XrTrackSelector.select(template, surface)
    RemoteBox(modifier = RemoteModifier.background(Color.Black.rc).padding(12.rdp)) {
        RemoteBox(modifier = RemoteModifier.size(widthDp.rdp, heightDp.rdp)) {
            XrTrackTemplateRenderer.renderRemoteCompose(template, archetype, surface).invoke()
        }
    }
}
