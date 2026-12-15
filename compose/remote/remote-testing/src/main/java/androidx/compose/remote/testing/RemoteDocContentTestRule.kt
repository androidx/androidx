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
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A [TestRule] that allows you to set a Remote Compose content without the necessity to provide a
 * host for the content. The host, such as an Activity, will be created by the test rule.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteDocContentTestRule
private constructor(
    /** [ComposeContentTestRule] used by this [TestRule]. */
    public val composeTestRule: ComposeContentTestRule
) : TestRule {

    public constructor() : this(createComposeRule())

    /**
     * Creates a [RemoteDocContentTestRule] configured via [config].
     *
     * @param config The [ComposeUiTestConfig] used to configure the underlying Compose test rule.
     */
    public constructor(config: ComposeUiTestConfig) : this(createComposeRule(config))

    override fun apply(base: Statement, description: Description): Statement =
        composeTestRule.apply(base, description)

    /**
     * Sets the given [CoreDocument] as a content of the current screen.
     *
     * @param playComposableWrapper optional wrapper composable invoked around the player content
     */
    public fun setContent(
        coreDocument: CoreDocument,
        player: RemoteBaseDocContentTester.Player = DefaultDocPlayer,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        RemoteBaseDocContentTester(composeTestRule)
            .setContentInternal(
                coreDocument = coreDocument,
                player = player,
                size = size,
                playComposableWrapper = playComposableWrapper,
            )
    }

    /**
     * Decodes serialized Remote Compose [document] bytes and sets content on the test host.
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
        val tester = RemoteDocContentTester(composeTestRule)
        tester.setUpPlayer(
            player = player,
            profile = profile,
            decorator = { playComposableWrapper(it) },
            clock = clock,
        )
        tester.setContent(document)
    }
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return The captured hierarchy rendering as an image.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteDocContentTestRule.captureRootToImage(): ImageBitmap =
    composeTestRule.captureRootNodeToImage()
