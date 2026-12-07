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

import androidx.activity.ComponentActivity
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.compose.capture.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResourceOwner
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import kotlinx.coroutines.test.TestResult

/**
 * Provides a scope with Remote Compose document playback helpers.
 *
 * Use [runRemoteDocComposeUiTest] to start a test and call [setContent] with serialized Remote
 * Compose document bytes to decode and render content.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public open class RemoteDocComposeUiTest internal constructor(composeTest: ComposeUiTest) {

    internal val tester: RemoteDocContentTester = RemoteDocContentTester(composeTest)

    /** Sets [coreDocument] as the content of the test host. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setContent(
        coreDocument: CoreDocument,
        player: RemoteBaseDocContentTester.Player = DefaultDocPlayer,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        tester.setContent(
            coreDocument = coreDocument,
            player = player,
            size = size,
            playComposableWrapper = playComposableWrapper,
        )
    }

    /**
     * Decodes serialized Remote Compose [document] bytes and sets content on the host.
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
     * @param playComposableWrapper optional wrapper composable invoked around the player content
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     */
    public fun setContent(
        document: ByteArray,
        profile: RemoteProfile? = null,
        clock: RemoteClock = RemoteClock.System,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        tester.setContent(
            document = document,
            profile = profile,
            clock = clock,
            playComposableWrapper = playComposableWrapper,
        )
    }

    /**
     * Decodes serialized Remote Compose [document] bytes and renders content with [player].
     *
     * Invalid document headers, unsupported [profile] API levels, or operations unsupported by
     * [profile] throw an exception at decode time before composing content.
     *
     * @param document non-empty serialized Remote Compose document bytes
     * @param player [RemoteBaseDocContentTester.Player] used to render the decoded document;
     *   receives [Size.Zero] so sizing is controlled by the player or [playComposableWrapper]
     * @param profile optional [RemoteProfile] configuring the buffer before decoding
     * @param clock [RemoteClock] used by the decoded document during playback
     * @param playComposableWrapper optional wrapper composable invoked around the player content
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setContent(
        document: ByteArray,
        player: RemoteBaseDocContentTester.Player,
        profile: RemoteProfile? = null,
        clock: RemoteClock = RemoteClock.System,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        tester.setContent(
            document = document,
            profile = profile,
            clock = clock,
            player = player,
            playComposableWrapper = playComposableWrapper,
        )
    }
}

/**
 * Provides a [RemoteDocComposeUiTest] scope backed by an [AndroidComposeUiTest] hosting [A].
 *
 * @param A activity type launched for the test
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AndroidRemoteDocComposeUiTest<A : ComponentActivity>
internal constructor(private val androidComposeTest: AndroidComposeUiTest<A>) :
    RemoteDocComposeUiTest(androidComposeTest), IdlingResourceOwner by androidComposeTest {

    /** Returns the current activity instance, or `null` if none is available. */
    public val activity: A?
        get() = androidComposeTest.activity
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return captured hierarchy rendering as an image
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteDocComposeUiTest.captureRootToImage(): ImageBitmap = tester.captureRootToImage()

/**
 * Runs a Compose UI test with a [RemoteDocComposeUiTest] scope.
 *
 * @param block suspendable test body executed with a [RemoteDocComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun runRemoteDocComposeUiTest(block: suspend RemoteDocComposeUiTest.() -> Unit): TestResult =
    runAndroidRemoteDocComposeUiTest(ComponentActivity::class.java, block)

/**
 * Runs a Compose UI test with a [RemoteDocComposeUiTest] scope configured via [config].
 *
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with a [RemoteDocComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun runRemoteDocComposeUiTest(
    config: ComposeUiTestConfig,
    block: suspend RemoteDocComposeUiTest.() -> Unit,
): TestResult = runAndroidRemoteDocComposeUiTest(ComponentActivity::class.java, config, block)

/**
 * Runs an Android Compose UI test with a custom activity and [AndroidRemoteDocComposeUiTest] scope.
 *
 * @param A activity type to launch for the test
 * @param activityClass class of the activity to launch
 * @param block suspendable test body executed with an [AndroidRemoteDocComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <A : ComponentActivity> runAndroidRemoteDocComposeUiTest(
    activityClass: Class<A>,
    block: suspend AndroidRemoteDocComposeUiTest<A>.() -> Unit,
): TestResult =
    runAndroidComposeUiTest(activityClass) { AndroidRemoteDocComposeUiTest(this).block() }

/**
 * Runs an Android Compose UI test with a custom activity and [AndroidRemoteDocComposeUiTest] scope
 * configured via [config].
 *
 * @param A activity type to launch for the test
 * @param activityClass class of the activity to launch
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with an [AndroidRemoteDocComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <A : ComponentActivity> runAndroidRemoteDocComposeUiTest(
    activityClass: Class<A>,
    config: ComposeUiTestConfig,
    block: suspend AndroidRemoteDocComposeUiTest<A>.() -> Unit,
): TestResult =
    runAndroidComposeUiTest(activityClass, config) { AndroidRemoteDocComposeUiTest(this).block() }

/**
 * Runs an Android Compose UI test with a reified activity and [AndroidRemoteDocComposeUiTest]
 * scope.
 *
 * @param A activity type to launch for the test
 * @param block suspendable test body executed with an [AndroidRemoteDocComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified A : ComponentActivity> runAndroidRemoteDocComposeUiTest(
    noinline block: suspend AndroidRemoteDocComposeUiTest<A>.() -> Unit
): TestResult = runAndroidRemoteDocComposeUiTest(A::class.java, block)

/**
 * Runs an Android Compose UI test with a reified activity and [AndroidRemoteDocComposeUiTest] scope
 * configured via [config].
 *
 * @param A activity type to launch for the test
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with an [AndroidRemoteDocComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified A : ComponentActivity> runAndroidRemoteDocComposeUiTest(
    config: ComposeUiTestConfig,
    noinline block: suspend AndroidRemoteDocComposeUiTest<A>.() -> Unit,
): TestResult = runAndroidRemoteDocComposeUiTest(A::class.java, config, block)
