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
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/**
 * Tests Remote Compose content creation and custom playback in [ComposeContentTestRule] or
 * [ComposeUiTest].
 *
 * Instead of calling [ComposeContentTestRule.setContent] or [ComposeUiTest.setContent] directly,
 * call [setContent] on this tester.
 *
 * Call [setUpSize], [setUpCreation], and [setUpPlayer] before calling [setContent].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteBaseContentTester
private constructor(
    private val setHostContent: (@Composable () -> Unit) -> Unit,
    internal val captureRootNode: () -> ImageBitmap,
) {

    @Volatile private var isContentSet = false
    private var size: Size? = null
    private var creationSetup: CreationSetup? = null
    private var playerSetup: PlayerSetup? = null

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
     * Sets the size at which [setContent] plays the content.
     *
     * @param size size passed to the configured [Player]
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpSize(size: Size) {
        checkContentNotSet("setUpSize")
        this.size = size
    }

    /**
     * Configures how [setContent] captures the content.
     *
     * Each call replaces the whole creation configuration, so a parameter that is left out goes
     * back to its default.
     *
     * @param creation [Creation] used to capture the content
     * @param onCoreDocumentCreated callback invoked with the captured [CoreDocument]
     * @param composableWrapper wrapper composable invoked around the capture of the content
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpCreation(
        creation: Creation,
        onCoreDocumentCreated: ((CoreDocument) -> Unit)? = null,
        composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = { it() },
    ) {
        checkContentNotSet("setUpCreation")
        creationSetup =
            CreationSetup(
                creation = creation,
                onCoreDocumentCreated = onCoreDocumentCreated,
                composableWrapper = composableWrapper,
            )
    }

    /**
     * Configures how [setContent] plays the content.
     *
     * Each call replaces the whole player configuration, so a parameter that is left out goes back
     * to its default.
     *
     * @param player [Player] used to render the captured document
     * @param composableWrapper wrapper composable invoked around the player content
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpPlayer(
        player: Player,
        composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = { it() },
    ) {
        checkContentNotSet("setUpPlayer")
        playerSetup = PlayerSetup(player = player, composableWrapper = composableWrapper)
    }

    /**
     * Captures and plays [composable] as the content of the test host, using the configuration set
     * with [setUpSize], [setUpCreation], and [setUpPlayer].
     *
     * @param composable Remote Compose content to capture and play
     * @throws IllegalStateException if size, creation or player has not been set
     */
    public fun setContent(composable: @RemoteComposable @Composable () -> Unit) {
        val size = checkNotNull(size) { "setUpSize must be called before setContent." }
        val creationSetup =
            checkNotNull(creationSetup) { "setUpCreation must be called before setContent." }
        val playerSetup =
            checkNotNull(playerSetup) { "setUpPlayer must be called before setContent." }
        isContentSet = true
        setHostContent {
            val documentState = remember { mutableStateOf<RecordedDocument?>(null) }
            val creationContent: @Composable () -> Unit = {
                val docState =
                    creationSetup.creation.rememberRemoteDocument(composable = composable)
                documentState.value = docState.value
            }
            creationSetup.composableWrapper(creationContent)

            documentState.value?.let {
                creationSetup.onCoreDocumentCreated?.invoke(it.coreDocument)

                val playContent: @Composable () -> Unit = {
                    playerSetup.player.Play(document = it, size = size)
                }
                playerSetup.composableWrapper { playContent() }
            }
        }
    }

    public interface Creation {
        @Composable
        public fun rememberRemoteDocument(
            composable: @RemoteComposable @Composable () -> Unit
        ): MutableState<RecordedDocument?>
    }

    public interface Player {
        @Composable public fun Play(document: RecordedDocument, size: Size)
    }

    internal fun checkContentNotSet(functionName: String) {
        check(!isContentSet) { "$functionName must be called before setContent." }
    }
}

/** Creation configuration that [RemoteBaseContentTester.setUpCreation] stores for `setContent`. */
private class CreationSetup(
    val creation: RemoteBaseContentTester.Creation,
    val onCoreDocumentCreated: ((CoreDocument) -> Unit)?,
    val composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit),
)

/** Player configuration that [RemoteBaseContentTester.setUpPlayer] stores for `setContent`. */
private class PlayerSetup(
    val player: RemoteBaseContentTester.Player,
    val composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit),
)

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return captured hierarchy rendering as an image
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteBaseContentTester.captureRootToImage(): ImageBitmap = captureRootNode()
