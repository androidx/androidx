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

package androidx.compose.remote.integration.demos.modifier

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.creation.compose.action.valueChangeAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.combinedClickable
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.integration.demos.common.RemoteDemo
import androidx.compose.remote.tooling.preview.RemoteComponentPreview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private const val CLICK_ACTION = "clickAction"

@Suppress(
    "RestrictedApiAndroidX"
) // Referring to RemoteComponentPreview, combinedClickable, remote-core
@Composable
fun CombinedClickableDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val experimentalProfile =
        Profile(
            RcPlatformProfiles.ANDROIDX.apiLevel,
            RcPlatformProfiles.ANDROIDX.operationsProfiles or RcProfiles.PROFILE_EXPERIMENTAL,
            RcPlatformProfiles.ANDROIDX.platform,
            RcPlatformProfiles.ANDROIDX.profileFactory,
        )

    RemoteDemo(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        profile = experimentalProfile,
        onDocument = onDocument,
    ) {
        CombinedClickableDemoContent()
    }
}

@Suppress("RestrictedApiAndroidX") // Referring to remote-core, remote-creation-core
@RemoteComponentPreview
@Composable
@RemoteComposable
private fun CombinedClickableDemoContent() {
    val clickCounter = remember { MutableRemoteInt(0) }
    val doubleClickCounter = remember { MutableRemoteInt(0) }
    val longClickCounter = remember { MutableRemoteInt(0) }
    val onClickAction = valueChangeAction(clickCounter, clickCounter + 1.ri)
    val onLongClickAction = valueChangeAction(longClickCounter, longClickCounter + 1.ri)
    val onDoubleClickAction = valueChangeAction(doubleClickCounter, doubleClickCounter + 1.ri)

    RemoteColumn(modifier = RemoteModifier.fillMaxSize()) {
        RemoteText("Single: ".rs + clickCounter.toRemoteString(), color = Color.Black.rc)
        RemoteText("Double: ".rs + doubleClickCounter.toRemoteString(), color = Color.Black.rc)
        RemoteText("Long: ".rs + longClickCounter.toRemoteString(), color = Color.Black.rc)
        RemoteBox(
            modifier =
                RemoteModifier.size(width = 200.rdp, height = 100.rdp)
                    .background(RemoteColor(Color.LightGray))
                    .combinedClickable(
                        onClick = onClickAction,
                        onLongClick = onLongClickAction,
                        onDoubleClick = onDoubleClickAction,
                    )
                    .padding(RemoteDp(16.dp)),
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteText("Tap me!".rs)
        }
    }
}
