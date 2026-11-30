/*
 * Copyright 2025 The Android Open Source Project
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

import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.tooling.preview.RemoteContentPreview
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.wear.compose.remote.material3.RemoteCircularProgressIndicator
import androidx.wear.compose.remote.material3.RemoteProgressIndicatorDefaults
import androidx.wear.compose.remote.material3.previews.utils.ProfilePreviewParameterProvider
import androidx.wear.compose.remote.material3.samples.RemoteCircularProgressIndicatorAnimatedSample
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices

@WearPreviewDevices
@Composable
private fun RemoteCircularProgressIndicatorPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) { Container { RemoteCircularProgressEnabled() } }
}

@Composable
fun RemoteCircularProgressEnabled() {
    RemoteCircularProgressIndicator(modifier = RemoteModifier.size(100.rdp), progress = 0.75f.rf)
}

@WearPreviewDevices
@Composable
private fun RemoteCircularProgressNoGapCustomAnglePreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) {
        Container { RemoteCircularProgressNoGapCustomAngle() }
    }
}

@Composable
fun RemoteCircularProgressNoGapCustomAngle() {
    RemoteCircularProgressIndicator(
        modifier = RemoteModifier.size(150.rdp),
        progress = 0.75f.rf,
        startAngle = 135f.rf,
        endAngle = 45f.rf,
        gapSize = 0.rdp,
    )
}

@WearPreviewDevices
@Composable
private fun RemoteCircularProgressIndicatorCustomColorPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) {
        Container { RemoteCircularProgressIndicatorCustomColor() }
    }
}

@Composable
fun RemoteCircularProgressIndicatorCustomColor() {
    RemoteCircularProgressIndicator(
        modifier = RemoteModifier.size(150.rdp),
        progress = 0.75f.rf,
        colors =
            RemoteProgressIndicatorDefaults.colors(
                indicatorColor = Color.Red.rc,
                trackColor = Color.Blue.rc,
            ),
    )
}

@WearPreviewDevices
@Composable
private fun RemoteCircularProgressIndicatorDisabledPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) {
        Container { RemoteCircularProgressIndicatorDisabled() }
    }
}

@Composable
fun RemoteCircularProgressIndicatorDisabled() {
    RemoteCircularProgressIndicator(
        modifier = RemoteModifier.size(150.rdp),
        progress = 0.75f.rf,
        enabled = false.rb,
    )
}

@Composable
fun RemoteCircularProgressIndeterminate() {
    RemoteCircularProgressIndicator()
}

@WearPreviewDevices
@Composable
public fun RemoteCircularProgressIndeterminatePreview() {
    RemoteContentPreview { Container { RemoteCircularProgressIndeterminate() } }
}

@WearPreviewDevices
@Composable
public fun RemoteCircularProgressIndicatorAnimatedPreview() {
    RemoteContentPreview { Container { RemoteCircularProgressIndicatorAnimatedSample() } }
}

@Composable
@RemoteComposable
private fun Container(
    modifier: RemoteModifier = RemoteModifier.fillMaxSize(),
    content: @Composable @RemoteComposable () -> Unit,
) {
    RemoteBox(modifier, contentAlignment = RemoteAlignment.Center, content = { content() })
}

@Composable
@RemoteComposable
public fun RemoteCircularProgressLargeStrokeLargeScreen() {
    Container(modifier = RemoteModifier.size(250.rdp)) {
        RemoteCircularProgressIndicator(
            progress = 0.75f.rf,
            strokeWidth = RemoteProgressIndicatorDefaults.largeStrokeWidth(250.rdp),
        )
    }
}

@WearPreviewDevices
@Composable
public fun RemoteCircularProgressLargeStrokeLargeScreenPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) { RemoteCircularProgressLargeStrokeLargeScreen() }
}

@Composable
@RemoteComposable
public fun RemoteCircularProgressLargeStrokeSmallScreen() {
    Container(modifier = RemoteModifier.size(192.rdp)) {
        RemoteCircularProgressIndicator(
            progress = 0.75f.rf,
            strokeWidth = RemoteProgressIndicatorDefaults.largeStrokeWidth(192.rdp),
        )
    }
}

@WearPreviewDevices
@Composable
public fun RemoteCircularProgressLargeStrokeSmallScreenPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) { RemoteCircularProgressLargeStrokeSmallScreen() }
}

@Composable
@RemoteComposable
public fun RemoteCircularProgressSmallStrokeLargeScreen() {
    Container(modifier = RemoteModifier.size(250.rdp)) {
        RemoteCircularProgressIndicator(
            progress = 0.75f.rf,
            strokeWidth = RemoteProgressIndicatorDefaults.smallStrokeWidth(250.rdp),
        )
    }
}

@WearPreviewDevices
@Composable
public fun RemoteCircularProgressSmallStrokeLargeScreenPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) { RemoteCircularProgressSmallStrokeLargeScreen() }
}

@Composable
@RemoteComposable
public fun RemoteCircularProgressSmallStrokeSmallScreen() {
    Container(modifier = RemoteModifier.size(192.rdp)) {
        RemoteCircularProgressIndicator(
            progress = 0.75f.rf,
            strokeWidth = RemoteProgressIndicatorDefaults.smallStrokeWidth(192.rdp),
        )
    }
}

@WearPreviewDevices
@Composable
public fun RemoteCircularProgressSmallStrokeSmallScreenPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) {
    RemoteContentPreview(profile = profile) { RemoteCircularProgressSmallStrokeSmallScreen() }
}
