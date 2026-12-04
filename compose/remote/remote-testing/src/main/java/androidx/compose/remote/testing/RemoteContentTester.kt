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

package androidx.compose.remote.testing

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.player.compose.RemoteDocumentPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/**
 * Tests Remote Compose content creation and playback in [ComposeContentTestRule] or
 * [ComposeUiTest].
 *
 * Instead of calling [ComposeContentTestRule.setContent] or [ComposeUiTest.setContent] directly,
 * call [setContent] on this tester.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteContentTester
internal constructor(internal val baseTester: RemoteBaseContentTester) {

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        composeTestRule: ComposeContentTestRule
    ) : this(RemoteBaseContentTester(composeTestRule))

    public constructor(composeTest: ComposeUiTest) : this(RemoteBaseContentTester(composeTest))

    /** Captures and plays [composable] as the content of the test host. */
    public fun setContent(
        remoteCreationDisplayInfo: RemoteCreationDisplayInfo,
        profile: Profile = RcPlatformProfiles.ANDROIDX,
        writerEvents: RemoteWriterEvents = RemoteWriterEvents(),
        clock: RemoteClock = RemoteClock.SYSTEM,
        creationComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
        onCoreDocumentCreated: ((CoreDocument) -> Unit)? = null,
        player: RemoteBaseContentTester.Player = DefaultContentPlayer,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
        composable: @RemoteComposable @Composable () -> Unit,
    ) {
        baseTester.setContent(
            creation =
                DefaultContentCreation(
                    remoteCreationDisplayInfo = remoteCreationDisplayInfo,
                    profile = profile,
                    writerEvents = writerEvents,
                    clock = clock,
                ),
            creationComposableWrapper = creationComposableWrapper,
            onCoreDocumentCreated = onCoreDocumentCreated,
            player = player,
            size =
                Size(
                    remoteCreationDisplayInfo.width.toFloat(),
                    remoteCreationDisplayInfo.height.toFloat(),
                ),
            playComposableWrapper = playComposableWrapper,
            composable = composable,
        )
    }
}

internal class DefaultContentCreation(
    private val remoteCreationDisplayInfo: RemoteCreationDisplayInfo,
    private val profile: Profile,
    private val writerEvents: RemoteWriterEvents,
    private val clock: RemoteClock,
) : RemoteBaseContentTester.Creation {
    @Composable
    override fun rememberRemoteDocument(
        composable: @RemoteComposable @Composable (() -> Unit)
    ): MutableState<RecordedDocument?> =
        rememberRecordedDocument(
            creationDisplayInfo = remoteCreationDisplayInfo,
            profile = profile,
            writerEvents = writerEvents,
            clock = clock,
            content = composable,
        )
}

internal object DefaultContentPlayer : RemoteBaseContentTester.Player {
    @Composable
    override fun Play(document: RecordedDocument, size: Size) {
        RemoteDocumentPlayer(
            document = document.coreDocument,
            documentWidth = size.width.toInt(),
            documentHeight = size.height.toInt(),
        )
    }
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return captured hierarchy rendering as an image
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteContentTester.captureRootToImage(): ImageBitmap = baseTester.captureRootToImage()
