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

package androidx.wear.compose.remote.material3.samples

import androidx.annotation.Sampled
import androidx.compose.remote.creation.compose.action.hostAction
import androidx.compose.remote.creation.compose.action.valueChangeAction
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.RemoteText
import androidx.wear.compose.remote.material3.RemoteTextButton
import androidx.wear.compose.remote.material3.RemoteTextButtonDefaults
import androidx.wear.compose.remote.material3.previews.utils.RemoteComponentPreviewWrapper
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices

@Sampled
@Composable
@WearPreviewDevices
@PreviewWrapper(RemoteComponentPreviewWrapper::class)
fun RemoteTextButtonSimpleSample(modifier: RemoteModifier = RemoteModifier) {
    val tapCount = remember { MutableRemoteInt(0) }
    val text = "+".rs + tapCount.toRemoteString()

    RemoteTextButton(
        onClick = valueChangeAction(tapCount, tapCount + 1.ri),
        modifier = modifier,
        colors =
            RemoteTextButtonDefaults.textButtonColors(
                containerColor = RemoteMaterialTheme.colorScheme.primary,
                contentColor = RemoteMaterialTheme.colorScheme.onPrimary,
                disabledContainerColor =
                    RemoteMaterialTheme.colorScheme.primary.copy(alpha = 0.12f.rf),
                disabledContentColor = RemoteMaterialTheme.colorScheme.primary.copy(0.38f.rf),
            ),
    ) {
        RemoteText(text = text)
    }
}

@Sampled
@Composable
@WearPreviewDevices
@PreviewWrapper(RemoteComponentPreviewWrapper::class)
fun RemoteFilledTonalTextButtonSample(modifier: RemoteModifier = RemoteModifier) {
    val tapCount = remember { MutableRemoteInt(0) }
    val text = "+".rs + tapCount.toRemoteString()

    RemoteTextButton(
        onClick = valueChangeAction(tapCount, tapCount + 1.ri),
        modifier = modifier,
        colors = RemoteTextButtonDefaults.filledTonalTextButtonColors(),
    ) {
        RemoteText(text = text)
    }
}

@Sampled
@RemoteComposable
@Composable
@WearPreviewDevices
@PreviewWrapper(RemoteComponentPreviewWrapper::class)
fun RemoteTextButtonWithCornerAnimationSample(modifier: RemoteModifier = RemoteModifier) {
    RemoteTextButton(
        onClick = hostAction("button_click".rs),
        modifier = modifier,
        shapes = RemoteTextButtonDefaults.animatedShapes(),
        colors =
            RemoteTextButtonDefaults.textButtonColors(
                containerColor = RemoteMaterialTheme.colorScheme.primary,
                contentColor = RemoteMaterialTheme.colorScheme.onPrimary,
                disabledContainerColor =
                    RemoteMaterialTheme.colorScheme.primary.copy(alpha = 0.12f.rf),
                disabledContentColor = RemoteMaterialTheme.colorScheme.primary.copy(0.38f.rf),
            ),
    ) {
        RemoteText(text = "ABC".rs)
    }
}
