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
import androidx.compose.remote.creation.compose.capture.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.remote.creation.compose.capture.heightDp
import androidx.compose.remote.creation.compose.capture.toCoreProfile
import androidx.compose.remote.creation.compose.capture.toCoreRemoteClock
import androidx.compose.remote.creation.compose.capture.widthDp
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
 *
 * Functions whose names start with `setUp` configure [setContent] when it is called with only a
 * document. With more parameters, [setContent] uses only its arguments.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteBaseDocContentTester
private constructor(
    private val setHostContent: (@Composable () -> Unit) -> Unit,
    internal val captureRootNode: () -> ImageBitmap,
) {

    @Volatile private var isContentSet = false
    internal var displayInfo: RemoteCreationDisplayInfo? = null
        private set

    private var playerSetup: DocumentPlayerSetup? = null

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
     * Configures [setContent] to decode and play serialized document bytes with [player].
     *
     * Supply [decorator] to constrain the player's size, apply modifiers (such as a background
     * color or padding), or provide `CompositionLocal` values around the player.
     *
     * Each call replaces the whole configuration, so a parameter that is left out goes back to its
     * default.
     *
     * @param player [Player] used to render the decoded document; receives the width and height in
     *   dp of the display info set with [setUpDisplayInfo]. Without a display info it receives
     *   [Size.Zero], and sizing is controlled by the player or [decorator].
     * @param profile optional [RemoteProfile] configuring the buffer before decoding
     * @param decorator optional [RemoteTestDecorator] wrapping the player content
     * @param clock [RemoteClock] used by the decoded document during playback
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpPlayer(
        player: Player,
        profile: RemoteProfile? = null,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        checkContentNotSet("setUpPlayer")
        playerSetup =
            DocumentPlayerSetup(
                player = player,
                profile = profile,
                decorator = decorator,
                clock = clock,
            )
    }

    /**
     * Sets the display info that gives the size at which [setContent] plays the document.
     *
     * The player set with [setUpPlayer] receives the width and height in dp of
     * [remoteCreationDisplayInfo] (using its width, height, and density) as its size, or
     * [Size.Zero] when `null`. The other values of [remoteCreationDisplayInfo] are not used.
     * Passing `null` (or calling without arguments) clears a previously set display info. A later
     * [setUpPlayer] call keeps the display info.
     *
     * @param remoteCreationDisplayInfo display info whose width and height in dp become the player
     *   size, or `null` to clear the display info
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpDisplayInfo(remoteCreationDisplayInfo: RemoteCreationDisplayInfo? = null) {
        checkContentNotSet("setUpDisplayInfo")
        displayInfo = remoteCreationDisplayInfo
    }

    /**
     * Decodes the serialized Remote Compose [document] bytes and sets it as the content of the test
     * host, using the configuration set with [setUpPlayer] and [setUpDisplayInfo]. May only be
     * called once per test.
     *
     * Invalid document headers, unsupported profile API levels, or operations unsupported by the
     * profile throw an exception at decode time before composing content.
     *
     * @param document non-empty serialized Remote Compose document bytes
     * @throws IllegalStateException if [setUpPlayer] has not been called or content has already
     *   been set
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     * @throws RuntimeException if decoding [document] fails (for example, malformed bytes or
     *   operations unsupported by the profile)
     */
    public fun setContent(document: ByteArray) {
        val setup = checkNotNull(playerSetup) { "setUpPlayer must be called before setContent." }
        setContent(
            decodeNonEmptyDocument(
                document = document,
                profile = setup.profile,
                clock = setup.clock,
            )
        )
    }

    /**
     * Sets [coreDocument] as the content of the test host, using the player and decorator set with
     * [setUpPlayer] and the display info set with [setUpDisplayInfo].
     *
     * [coreDocument] is already decoded, so the profile and the clock set with [setUpPlayer] are
     * not used.
     *
     * @param coreDocument decoded document to play
     * @throws IllegalStateException if [setUpPlayer] has not been called
     */
    public fun setContent(coreDocument: CoreDocument) {
        val setup = checkNotNull(playerSetup) { "setUpPlayer must be called before setContent." }
        setContent(
            coreDocument = coreDocument,
            player = setup.player,
            size = playerSize,
            playComposableWrapper = { content ->
                setup.decorator?.Decoration(content) ?: content()
            },
        )
    }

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
        isContentSet = true
        setHostContent {
            playComposableWrapper { player.Play(coreDocument = coreDocument, size = size) }
        }
    }

    public interface Player {
        @Composable public fun Play(coreDocument: CoreDocument, size: Size)
    }

    /** The width and height in dp of [displayInfo], or [Size.Zero] without a display info. */
    private val playerSize: Size
        get() = displayInfo?.let { Size(it.widthDp.value, it.heightDp.value) } ?: Size.Zero

    private fun checkContentNotSet(functionName: String) {
        check(!isContentSet) { "$functionName must be called before setContent." }
    }
}

/** Configuration that [RemoteBaseDocContentTester.setUpPlayer] stores for `setContent`. */
private class DocumentPlayerSetup(
    val player: RemoteBaseDocContentTester.Player,
    val profile: RemoteProfile?,
    val decorator: RemoteTestDecorator?,
    val clock: RemoteClock,
)

/**
 * Decodes the serialized Remote Compose [document] bytes.
 *
 * @throws IllegalArgumentException if [document] is empty or decodes to no operations
 */
internal fun decodeNonEmptyDocument(
    document: ByteArray,
    profile: RemoteProfile?,
    clock: RemoteClock,
): CoreDocument {
    require(document.isNotEmpty()) { "document must not be empty" }
    val coreDocument =
        decodeDocument(
            bytes = document,
            profile = profile?.toCoreProfile(),
            clock = clock.toCoreRemoteClock(),
        )
    require(coreDocument.operations.isNotEmpty()) {
        "Failed to decode document: invalid header or unsupported profile API level"
    }
    return coreDocument
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return captured hierarchy rendering as an image
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteBaseDocContentTester.captureRootToImage(): ImageBitmap = captureRootNode()
