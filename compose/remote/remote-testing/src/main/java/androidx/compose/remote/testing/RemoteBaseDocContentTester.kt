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
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/**
 * Helper for testing Remote Compose [CoreDocument] playback in an existing Compose test host, such
 * as a [ComposeContentTestRule] or [ComposeUiTest].
 *
 * Instead of calling [ComposeContentTestRule.setContent] or [ComposeUiTest.setContent] directly,
 * call [setContent] on this tester.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteBaseDocContentTester
private constructor(
    private val setHostContent: (@Composable () -> Unit) -> Unit,
    internal val captureRootNode: () -> ImageBitmap,
) {

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        composeTestRule: ComposeContentTestRule
    ) : this(
        setHostContent = composeTestRule::setContent,
        captureRootNode = composeTestRule::captureRootNodeToImage,
    )

    public constructor(
        composeTest: ComposeUiTest
    ) : this(
        setHostContent = composeTest::setContent,
        captureRootNode = composeTest::captureRootNodeToImage,
    )

    /**
     * Sets the given [CoreDocument] as the content of the test host.
     *
     * @param coreDocument The [CoreDocument] to play.
     * @param player The [Player] implementation used to render [coreDocument].
     * @param size The target [Size] for rendering the document.
     * @param playComposableWrapper Optional wrapper composable invoked around the player content.
     */
    public fun setContent(
        coreDocument: CoreDocument,
        player: Player,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        setHostContent {
            playComposableWrapper { player.Play(coreDocument = coreDocument, size = size) }
        }
    }

    public interface Player {
        @Composable public fun Play(coreDocument: CoreDocument, size: Size)
    }
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return captured hierarchy rendering as an image
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteBaseDocContentTester.captureRootToImage(): ImageBitmap = captureRootNode()
