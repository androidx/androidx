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

package androidx.compose.remote.integration.demos.style.standardvsremote

import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.alpha
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The Remote Compose counterpart of [StyledButton].
 *
 * The look of the button is hardcoded for now: unlike [StyledButton] it does not take a style, so
 * the values that `demoButtonStyle` provides on the Compose side are written out here, including
 * the ones that change when the button is not [enabled].
 *
 * [StyledButton] reads its size from its style. This button takes it as [width] and [height]; a
 * `null` value leaves that side as large as the label and the content padding.
 */
@Suppress("RestrictedApiAndroidX")
@Composable
@RemoteComposable
internal fun RemoteStyledButton(
    text: RemoteString,
    onClick: RemoteAction,
    modifier: RemoteModifier = RemoteModifier,
    width: RemoteDp? = null,
    height: RemoteDp? = null,
    enabled: Boolean = true,
) {
    val shape = RemoteRoundedCornerShape(18.rdp)
    val background = if (enabled) Color(0xFF1976D2) else Color(0xFFE0E0E0)
    val contentColor = if (enabled) Color.White else Color(0xFF9E9E9E)
    var sizedModifier = modifier
    if (width != null) {
        sizedModifier = sizedModifier.width(width)
    }
    if (height != null) {
        sizedModifier = sizedModifier.height(height)
    }
    if (!enabled) {
        // Like the graphics layer of StyledButton, the layer is only made when it is needed.
        sizedModifier = sizedModifier.alpha(0.5f.rf)
    }
    RemoteBox(
        modifier =
            sizedModifier
                .clip(shape)
                .background(background.rc)
                .clickable(onClick = onClick, enabled = enabled.rb)
                .padding(horizontal = 14.rdp, vertical = 8.rdp),
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteText(
            text = text,
            fontSize = 13.rsp,
            fontWeight = RemoteFontWeight.Medium,
            color = contentColor.rc,
        )
    }
}
