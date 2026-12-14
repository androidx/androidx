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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.creation.CreationDisplayInfo
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.integration.demos.common.RemoteDemo
import androidx.compose.remote.integration.demos.settings.LocalPlayerType
import androidx.compose.remote.integration.demos.settings.PLAYER_TYPE_COMPOSE
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * [RcPlatformProfiles.ANDROIDX] with the unified pointer input header flag turned on.
 *
 * `remote-creation-compose` has no API for the flag yet, so the writer factory of this profile adds
 * the header tag. See `remote-core/doc/POINTER_INPUT.md`.
 */
@Suppress("RestrictedApiAndroidX") // Referring to remote-core, remote-creation-core
private val unifiedPointerInputProfile =
    Profile(
        RcPlatformProfiles.ANDROIDX.apiLevel,
        RcPlatformProfiles.ANDROIDX.operationsProfiles,
        RcPlatformProfiles.ANDROIDX.platform,
    ) { creationDisplayInfo, profile, callback ->
        UnifiedPointerInputWriter(creationDisplayInfo, profile, callback)
    }

/**
 * Writes the same header as [RemoteComposeWriterAndroid] does for a [CreationDisplayInfo], plus
 * [Header.FEATURE_UNIFIED_POINTER_INPUT].
 */
@Suppress("RestrictedApiAndroidX") // Referring to remote-core, remote-creation-core
private class UnifiedPointerInputWriter(
    creationDisplayInfo: CreationDisplayInfo,
    profile: Profile,
    private val callback: Any?,
) :
    RemoteComposeWriterAndroid(
        profile,
        RemoteComposeWriter.hTag(Header.DOC_WIDTH, creationDisplayInfo.width),
        RemoteComposeWriter.hTag(Header.DOC_HEIGHT, creationDisplayInfo.height),
        RemoteComposeWriter.hTag(Header.DOC_CONTENT_DESCRIPTION, ""),
        RemoteComposeWriter.hTag(Header.DOC_PROFILES, profile.operationsProfiles),
        RemoteComposeWriter.hTag(
            Header.DOC_DENSITY_BEHAVIOR,
            creationDisplayInfo.densityBehavior,
        ),
        RemoteComposeWriter.hTag(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
    ) {
    override fun getWriterCallback(): Any? = callback
}

@Suppress("RestrictedApiAndroidX")
@Composable
fun StandardVsRemoteDemo(onDocument: (CoreDocument) -> Unit = {}) {
    // Only the view player supports unified pointer input. With the flag on, the embedded Compose
    // player would load operations that never receive pointer events.
    val remoteProfile =
        if (LocalPlayerType.current == PLAYER_TYPE_COMPOSE) {
            RcPlatformProfiles.ANDROIDX
        } else {
            unifiedPointerInputProfile
        }
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        // Column headers
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .background(Color(0xFFF5F5F5))
                    .padding(vertical = 10.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                BasicText(
                    text = "Compose",
                    style =
                        TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF212121),
                        ),
                )
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                BasicText(
                    text = "Remote Compose",
                    style =
                        TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF212121),
                        ),
                )
            }
        }

        // Horizontal divider
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFE0E0E0)))

        // Side-by-side columns: Compose on the left, single-document Remote Compose on the right
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) { ComposeColumnContent() }

            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color(0xFFE0E0E0)))

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                RemoteDemo(
                    modifier = Modifier.fillMaxSize(),
                    profile = remoteProfile,
                    onDocument = onDocument,
                ) {
                    RemoteComposeColumnContent()
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun StandardVsRemoteDemoPreview() {
    StandardVsRemoteDemo()
}
