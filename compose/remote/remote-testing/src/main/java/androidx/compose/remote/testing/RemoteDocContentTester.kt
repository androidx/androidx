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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.compose.capture.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.remote.player.compose.RemoteDocumentPlayer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import kotlin.math.roundToInt

/**
 * Helper for testing Remote Compose document playback in an existing [ComposeUiTest].
 *
 * Instead of calling [ComposeUiTest.setContent] directly, call [setContent] on this tester.
 *
 * Functions whose names start with `setUp` configure [setContent] when it is called with only a
 * document. With more parameters, [setContent] uses only its arguments.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteDocContentTester
internal constructor(internal val baseTester: RemoteBaseDocContentTester) {

    private val defaultPlayer =
        object : RemoteBaseDocContentTester.Player {
            @Composable
            override fun Play(coreDocument: CoreDocument, size: Size) {
                if (baseTester.displayInfo != null) {
                    DefaultDocPlayer.Play(coreDocument, size)
                } else {
                    FillContainerDocPlayer.Play(coreDocument, size)
                }
            }
        }

    init {
        // The initial configuration comes from the defaults of setUpPlayer, so that setContent uses
        // the same values when setUpPlayer is never called as when it is called without arguments.
        setUpPlayer()
    }

    /** Creates a [RemoteDocContentTester] backed by [composeTestRule]. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        composeTestRule: ComposeContentTestRule
    ) : this(RemoteBaseDocContentTester(composeTestRule))

    /** Creates a [RemoteDocContentTester] backed by [composeTest]. */
    public constructor(composeTest: ComposeUiTest) : this(RemoteBaseDocContentTester(composeTest))

    /**
     * Configures how [setContent] decodes and plays serialized document bytes, filling the
     * available bounds of its parent container by default. See
     * [RemoteBaseDocContentTester.setUpPlayer].
     */
    public fun setUpPlayer(
        profile: RemoteProfile? = null,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        baseTester.setUpPlayer(
            player = defaultPlayer,
            profile = profile,
            decorator = decorator,
            clock = clock,
        )
    }

    /**
     * Configures [setContent] to play the document with [player]. See
     * [RemoteBaseDocContentTester.setUpPlayer].
     */
    public fun setUpPlayer(
        player: RemoteBaseDocContentTester.Player,
        profile: RemoteProfile? = null,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        baseTester.setUpPlayer(
            player = player,
            profile = profile,
            decorator = decorator,
            clock = clock,
        )
    }

    /**
     * Sets the display info that gives the size at which [setContent] plays the document.
     *
     * With a display info, the default player plays the document at the width and height in dp of
     * [remoteCreationDisplayInfo] instead of filling its parent container. Passing `null` (or
     * calling without arguments) reverts to filling the parent container. See
     * [RemoteBaseDocContentTester.setUpDisplayInfo].
     */
    public fun setUpDisplayInfo(remoteCreationDisplayInfo: RemoteCreationDisplayInfo? = null) {
        baseTester.setUpDisplayInfo(remoteCreationDisplayInfo)
    }

    /**
     * Decodes the serialized Remote Compose [document] bytes and sets it as the content of the test
     * host, using the configuration set with [setUpPlayer] and [setUpDisplayInfo]. See
     * [RemoteBaseDocContentTester.setContent].
     */
    public fun setContent(document: ByteArray) {
        baseTester.setContent(document)
    }

    /**
     * Sets [coreDocument] as the content of the test host, using the player and decorator set with
     * [setUpPlayer] and the display info set with [setUpDisplayInfo]. If [setUpPlayer] has not been
     * called, its defaults apply.
     *
     * [coreDocument] is already decoded, so the profile and the clock set with [setUpPlayer] are
     * not used.
     */
    public fun setContent(coreDocument: CoreDocument) {
        baseTester.setContent(coreDocument)
    }

    /** Sets the given [CoreDocument] as the content of the test host. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setContent(
        coreDocument: CoreDocument,
        player: RemoteBaseDocContentTester.Player = DefaultDocPlayer,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        baseTester.setContent(
            coreDocument = coreDocument,
            player = player,
            size = size,
            playComposableWrapper = playComposableWrapper,
        )
    }

    /**
     * Decodes the serialized Remote Compose [document] bytes and sets it as the content of the test
     * host.
     *
     * By default, the player fills the available bounds of its parent container. Supply
     * [playComposableWrapper] to constrain the player's size, apply modifiers (such as a background
     * color or padding), or provide `CompositionLocal` values around the player.
     *
     * Invalid document headers, unsupported [profile] API levels, or operations unsupported by
     * [profile] throw an exception at decode time before composing content.
     *
     * @param document non-empty serialized Remote Compose document bytes
     * @param profile optional [RemoteProfile] configuring the buffer before decoding
     * @param clock [RemoteClock] used by the decoded document during playback
     * @param player [RemoteBaseDocContentTester.Player] used to render the decoded document;
     *   receives [Size.Zero] so sizing is controlled by the player or [playComposableWrapper]
     * @param playComposableWrapper optional wrapper composable invoked around the player content
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     * @throws RuntimeException if decoding [document] fails (for example, malformed bytes or
     *   operations unsupported by [profile])
     */
    public fun setContent(
        document: ByteArray,
        profile: RemoteProfile? = null,
        clock: RemoteClock = RemoteClock.System,
        player: RemoteBaseDocContentTester.Player = FillContainerDocPlayer,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        baseTester.setContent(
            coreDocument =
                decodeNonEmptyDocument(document = document, profile = profile, clock = clock),
            player = player,
            size = Size.Zero,
            playComposableWrapper = playComposableWrapper,
        )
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

internal object FillContainerDocPlayer : RemoteBaseDocContentTester.Player {
    @Composable
    override fun Play(coreDocument: CoreDocument, size: Size) {
        val windowSize = LocalWindowInfo.current.containerSize
        val density = LocalDensity.current
        val fallbackWidthDp = with(density) { windowSize.width.toDp().value.roundToInt() }
        val fallbackHeightDp = with(density) { windowSize.height.toDp().value.roundToInt() }
        RemoteDocumentPlayer(
            document = coreDocument,
            documentWidth = fallbackWidthDp,
            documentHeight = fallbackHeightDp,
            modifier = Modifier.fillMaxSize(),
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
