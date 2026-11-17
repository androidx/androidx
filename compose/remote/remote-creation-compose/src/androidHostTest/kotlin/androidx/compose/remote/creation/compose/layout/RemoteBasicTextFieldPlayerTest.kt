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

@file:OptIn(ExperimentalRemotePlayerApi::class)

package androidx.compose.remote.creation.compose.layout

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.capture.toRemoteProfile
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.player.compose.ExperimentalRemotePlayerApi
import androidx.compose.remote.player.compose.RcPlayerTestRule
import androidx.compose.remote.player.compose.embedded.RcPlayer
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Plays a document captured from [RemoteBasicTextField] in the embedded player and edits it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoteBasicTextFieldPlayerTest {
    @get:Rule val rule = RcPlayerTestRule()

    private val applicationContext = ApplicationProvider.getApplicationContext<Context>()

    private val experimentalProfile =
        Profile(
            CoreDocument.DOCUMENT_API_LEVEL,
            RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
            AndroidxRcPlatformServices(),
        ) { creationDisplayInfo, profile, callback ->
            RemoteComposeWriterAndroid(creationDisplayInfo, null, profile, callback)
        }

    @Test
    fun remoteBasicTextField_isEditableInTheEmbeddedPlayer() {
        val captured = runBlocking {
            captureSingleRemoteDocument(
                context = applicationContext,
                profile = experimentalProfile.toRemoteProfile(),
            ) {
                val name = remember { MutableRemoteString("") }
                RemoteColumn {
                    RemoteBasicTextField(
                        value = name,
                        keyboardOptions =
                            RemoteKeyboardOptions(
                                keyboardType = RemoteKeyboardType.Text,
                                imeAction = RemoteImeAction.Done,
                            ),
                        singleLine = true,
                        hint = "Your name".rs,
                    )
                    RemoteText(text = "Hello ".rs + name)
                }
            }
        }
        rule.setContent { Box(Modifier.size(300.dp)) { RcPlayer(capturedDocument = captured) } }
        rule.waitForIdle()

        rule.onNodeWithText("Your name").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("Nicolas")
        rule.waitForIdle()

        rule.onNodeWithText("Hello Nicolas").assertIsDisplayed()
    }
}
