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
import androidx.compose.foundation.layout.size
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.capture.heightDp
import androidx.compose.remote.creation.compose.capture.widthDp
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.player.compose.ExperimentalRemotePlayerApi
import androidx.compose.remote.player.compose.RemoteComposePlayerFlags
import androidx.compose.remote.player.compose.RemoteDocumentPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Tests Remote Compose content creation and playback in [ComposeContentTestRule] or
 * [ComposeUiTest].
 *
 * Instead of calling [ComposeContentTestRule.setContent] or [ComposeUiTest.setContent] directly,
 * call [setContent] on this tester.
 *
 * Functions whose names start with `setUp` configure [setContent] when it is called with only a
 * composable. Once any `setUp` function has been called, calling the parameterized [setContent]
 * overload throws [IllegalStateException] instead of ignoring the configuration.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteContentTester
internal constructor(internal val baseTester: RemoteBaseContentTester) {

    private var displayInfo: RemoteCreationDisplayInfo? = null
    private var creationConfig: CreationConfig = CreationConfig()

    init {
        baseTester.setDefaultPlayer(DefaultContentPlayer)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        composeTestRule: ComposeContentTestRule
    ) : this(RemoteBaseContentTester(composeTestRule))

    public constructor(composeTest: ComposeUiTest) : this(RemoteBaseContentTester(composeTest))

    /**
     * Sets the display info that [setContent] uses to capture the content and size the player when
     * it is called with only a composable.
     *
     * @param remoteCreationDisplayInfo display info used to capture the content and whose width and
     *   height in dp become the player size
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpDisplayInfo(remoteCreationDisplayInfo: RemoteCreationDisplayInfo) {
        baseTester.checkContentNotSet("setUpDisplayInfo")
        displayInfo = remoteCreationDisplayInfo
        baseTester.setUpSize(
            Size(
                remoteCreationDisplayInfo.widthDp.value,
                remoteCreationDisplayInfo.heightDp.value,
            )
        )
    }

    /**
     * Configures how [setContent] captures the content when it is called with only a composable.
     *
     * Each call replaces the whole creation configuration, so a parameter that is left out goes
     * back to its default.
     *
     * @param profile [Profile] used to capture the content
     * @param writerEvents [RemoteWriterEvents] used to capture the content
     * @param clock [RemoteClock] used to capture the content
     * @param onCoreDocumentCreated callback invoked with the captured [CoreDocument]
     * @param composableWrapper wrapper composable invoked around the capture of the content
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpCreation(
        profile: Profile = RcPlatformProfiles.ANDROIDX,
        writerEvents: RemoteWriterEvents = RemoteWriterEvents(),
        clock: RemoteClock = RemoteClock.SYSTEM,
        onCoreDocumentCreated: ((CoreDocument) -> Unit)? = null,
        composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = { it() },
    ) {
        baseTester.checkContentNotSet("setUpCreation")
        creationConfig =
            CreationConfig(
                profile = profile,
                writerEvents = writerEvents,
                clock = clock,
                onCoreDocumentCreated = onCoreDocumentCreated,
                composableWrapper = composableWrapper,
            )
        baseTester.markExplicitSetUp()
    }

    /**
     * Configures how [setContent] plays the content when it is called with only a composable. See
     * [RemoteBaseContentTester.setUpPlayer].
     */
    public fun setUpPlayer(
        player: RemoteBaseContentTester.Player = DefaultContentPlayer,
        composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = { it() },
    ) {
        baseTester.setUpPlayer(player = player, composableWrapper = composableWrapper)
    }

    /**
     * Captures and plays [composable] as the content of the test host, using the configuration set
     * with [setUpDisplayInfo], [setUpCreation] and [setUpPlayer]. See
     * [RemoteBaseContentTester.setContent].
     */
    public fun setContent(composable: @RemoteComposable @Composable () -> Unit) {
        val configuredDisplayInfo =
            checkNotNull(displayInfo) {
                "setUpDisplayInfo must be called before setContent(composable)."
            }
        val config = creationConfig
        baseTester.setDefaultCreation(
            creation =
                DefaultContentCreation(
                    remoteCreationDisplayInfo = configuredDisplayInfo,
                    profile = config.profile,
                    writerEvents = config.writerEvents,
                    clock = config.clock,
                ),
            onCoreDocumentCreated = config.onCoreDocumentCreated,
            composableWrapper = config.composableWrapper,
        )
        baseTester.setContent(composable)
    }

    /**
     * Captures and plays [composable] as the content of the test host.
     *
     * @throws IllegalStateException if any `setUp` function has been called
     */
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
                    remoteCreationDisplayInfo.widthDp.value,
                    remoteCreationDisplayInfo.heightDp.value,
                ),
            playComposableWrapper = playComposableWrapper,
            composable = composable,
        )
    }
}

/** Creation configuration that [RemoteContentTester.setUpCreation] stores for `setContent`. */
private class CreationConfig(
    val profile: Profile = RcPlatformProfiles.ANDROIDX,
    val writerEvents: RemoteWriterEvents = RemoteWriterEvents(),
    val clock: RemoteClock = RemoteClock.SYSTEM,
    val onCoreDocumentCreated: ((CoreDocument) -> Unit)? = null,
    val composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = { it() },
)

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
    @OptIn(ExperimentalRemotePlayerApi::class)
    @Composable
    override fun Play(document: RecordedDocument, size: Size) {
        RemoteDocumentPlayer(
            document = document.coreDocument,
            documentWidth = size.width.roundToInt(),
            documentHeight = size.height.roundToInt(),
            modifier =
                if (RemoteComposePlayerFlags.shouldPlayerWrapContentSize) {
                    Modifier
                } else {
                    Modifier.size(size.width.dp, size.height.dp)
                },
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
