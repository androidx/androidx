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

import androidx.compose.remote.creation.compose.action.hostAction
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.tooling.preview.RemoteContentPreview
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.wear.compose.remote.material3.RemoteSplitRadioButton
import androidx.wear.compose.remote.material3.RemoteText
import androidx.wear.compose.remote.material3.previews.utils.ProfilePreviewParameterProvider
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices

@Composable
@RemoteComposable
fun RemoteSplitRadioButtonSelected() {
    RemoteSplitRadioButton(
        selected = true.rb,
        onSelectionClick = testAction,
        selectionContentDescription = "Selected".rs,
        onContainerClick = testAction,
        label = { RemoteText("Selected".rs) },
    )
}

@WearPreviewDevices
@Composable
private fun RemoteSplitRadioButtonSelectedPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteSplitRadioButtonSelected() } }

@Composable
@RemoteComposable
fun RemoteSplitRadioButtonUnselected() {
    RemoteSplitRadioButton(
        selected = false.rb,
        onSelectionClick = testAction,
        selectionContentDescription = "Unselected".rs,
        onContainerClick = testAction,
        label = { RemoteText("Unselected".rs) },
    )
}

@WearPreviewDevices
@Composable
private fun RemoteSplitRadioButtonUnselectedPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) = RemoteContentPreview(profile = profile) { Container { RemoteSplitRadioButtonUnselected() } }

@Composable
@RemoteComposable
fun RemoteSplitRadioButtonDisabledSelected() {
    RemoteSplitRadioButton(
        selected = true.rb,
        enabled = false.rb,
        onSelectionClick = testAction,
        selectionContentDescription = "Disabled Selected".rs,
        onContainerClick = testAction,
        label = { RemoteText("Disabled Selected".rs) },
    )
}

@WearPreviewDevices
@Composable
private fun RemoteSplitRadioButtonDisabledSelectedPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) =
    RemoteContentPreview(profile = profile) {
        Container { RemoteSplitRadioButtonDisabledSelected() }
    }

@Composable
@RemoteComposable
fun RemoteSplitRadioButtonDisabledUnselected() {
    RemoteSplitRadioButton(
        selected = false.rb,
        enabled = false.rb,
        onSelectionClick = testAction,
        selectionContentDescription = "Disabled Unselected".rs,
        onContainerClick = testAction,
        label = { RemoteText("Disabled Unselected".rs) },
    )
}

@WearPreviewDevices
@Composable
private fun RemoteSplitRadioButtonDisabledUnselectedPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) =
    RemoteContentPreview(profile = profile) {
        Container { RemoteSplitRadioButtonDisabledUnselected() }
    }

@Composable
@RemoteComposable
fun RemoteSplitRadioButtonWithSecondaryLabel() {
    RemoteSplitRadioButton(
        selected = true.rb,
        onSelectionClick = testAction,
        selectionContentDescription = "With secondary label".rs,
        onContainerClick = testAction,
        label = { RemoteText("Primary label".rs) },
        secondaryLabel = { RemoteText("Secondary label".rs) },
    )
}

@WearPreviewDevices
@Composable
private fun RemoteSplitRadioButtonWithSecondaryLabelPreview(
    @PreviewParameter(ProfilePreviewParameterProvider::class) profile: RemoteProfile
) =
    RemoteContentPreview(profile = profile) {
        Container { RemoteSplitRadioButtonWithSecondaryLabel() }
    }

@Composable
@RemoteComposable
private fun Container(
    modifier: RemoteModifier = RemoteModifier.fillMaxSize(),
    content: @Composable @RemoteComposable () -> Unit,
) {
    RemoteBox(modifier, contentAlignment = RemoteAlignment.Center, content = { content() })
}

private val testAction = hostAction("testAction".rs, 1.rf)
