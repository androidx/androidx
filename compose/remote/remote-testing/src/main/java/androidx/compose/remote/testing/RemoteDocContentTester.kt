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
import androidx.compose.remote.player.compose.RemoteDocumentPlayer
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/**
 * Helper for testing Remote Compose document playback in an existing Compose test host, such as a
 * [ComposeContentTestRule] or [ComposeUiTest].
 *
 * Instead of calling [ComposeContentTestRule.setContent] or [ComposeUiTest.setContent] directly,
 * call [setContent] on this tester.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteDocContentTester
internal constructor(internal val baseTester: RemoteBaseDocContentTester) {

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        composeTestRule: ComposeContentTestRule
    ) : this(RemoteBaseDocContentTester(composeTestRule))

    public constructor(composeTest: ComposeUiTest) : this(RemoteBaseDocContentTester(composeTest))

    /** Sets the given [CoreDocument] as the content of the test host. */
    public fun setContent(
        coreDocument: CoreDocument,
        player: RemoteBaseDocContentTester.Player = DefaultDocPlayer,
        size: Size,
    ) {
        baseTester.setContent(coreDocument = coreDocument, player = player, size = size)
    }
}

internal object DefaultDocPlayer : RemoteBaseDocContentTester.Player {
    @Composable
    override fun Play(coreDocument: CoreDocument, size: Size) {
        RemoteDocumentPlayer(
            document = coreDocument,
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
public fun RemoteDocContentTester.captureRootToImage(): ImageBitmap =
    baseTester.captureRootToImage()
