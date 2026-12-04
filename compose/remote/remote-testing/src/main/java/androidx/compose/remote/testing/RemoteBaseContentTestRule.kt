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
import androidx.compose.remote.testing.RemoteBaseContentTester.Creation
import androidx.compose.remote.testing.RemoteBaseContentTester.Player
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
 *
 * The [CoreDocument] player implementation should be provided, giving the flexibility for
 * developers to choose their own implementation.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteBaseContentTestRule
private constructor(public val composeTestRule: ComposeContentTestRule) :
    TestRule, ComposeContentTestRule by composeTestRule {

    public constructor() : this(createComposeRule())

    /**
     * Creates a [RemoteBaseContentTestRule] configured via [config].
     *
     * @param config configuration for the underlying Compose test rule
     */
    public constructor(config: ComposeUiTestConfig) : this(createComposeRule(config))

    internal val tester: RemoteBaseContentTester = RemoteBaseContentTester(composeTestRule)

    override fun apply(base: Statement, description: Description): Statement =
        composeTestRule.apply(base, description)

    public fun setContent(
        creation: Creation,
        creationComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
        onCoreDocumentCreated: ((CoreDocument) -> Unit)? = null,
        player: Player,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
        composable: @RemoteComposable @Composable () -> Unit,
    ) {
        tester.setContent(
            creation = creation,
            creationComposableWrapper = creationComposableWrapper,
            onCoreDocumentCreated = onCoreDocumentCreated,
            player = player,
            size = size,
            playComposableWrapper = playComposableWrapper,
            composable = composable,
        )
    }
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return The captured hierarchy rendering as an image.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteBaseContentTestRule.captureRootToImage(): ImageBitmap = tester.captureRootToImage()
