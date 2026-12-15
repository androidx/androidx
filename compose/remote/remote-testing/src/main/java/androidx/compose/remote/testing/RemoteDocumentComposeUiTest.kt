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
import androidx.compose.remote.creation.compose.capture.AndroidX
import androidx.compose.remote.creation.compose.capture.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResourceOwner
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import kotlinx.coroutines.test.TestResult

/**
 * Provides a scope with Remote Compose document playback helpers.
 *
 * Use [runRemoteDocumentComposeUiTest] to start a test and call [setContent] with serialized Remote
 * Compose document bytes to decode and render content.
 */
public class RemoteDocumentComposeUiTest internal constructor(composeTest: ComposeUiTest) {

    internal val tester: RemoteDocContentTester = RemoteDocContentTester(composeTest)

    init {
        // Applies the defaults of this scope's setUpPlayer, which differ from the tester's, so that
        // setContent uses them when setUpPlayer is never called.
        setUpPlayer()
    }

    /**
     * Configures how [setContent] decodes and plays serialized document bytes.
     *
     * By default, the player fills the available bounds of its parent container. Supply [decorator]
     * to constrain the player's size, apply modifiers (such as a background color or padding), or
     * provide `CompositionLocal` values around the player.
     *
     * Each call replaces the whole configuration, so a parameter that is left out goes back to its
     * default.
     *
     * @sample androidx.compose.remote.testing.samples.RemoteDocumentComposeUiTestSetUpPlayerSample
     * @param profile [RemoteProfile] configuring the buffer before decoding. Defaults to
     *   [RemoteProfile.AndroidX].
     * @param decorator optional [RemoteTestDecorator] wrapping the player content. Defaults to
     *   `null` (invoking the content directly).
     * @param clock [RemoteClock] used by the decoded document during playback. Defaults to
     *   [RemoteClock.System].
     * @throws IllegalStateException if content has already been set
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setUpPlayer(
        profile: RemoteProfile = RemoteProfile.AndroidX,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        tester.setUpPlayer(profile = profile, decorator = decorator, clock = clock)
    }

    /**
     * Configures [setContent] to play the document with [player]. See
     * [RemoteBaseDocContentTester.setUpPlayer]; unlike that function, [profile] is non-null and
     * defaults to [RemoteProfile.AndroidX].
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setUpPlayer(
        player: RemoteBaseDocContentTester.Player,
        profile: RemoteProfile = RemoteProfile.AndroidX,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        tester.setUpPlayer(
            player = player,
            profile = profile,
            decorator = decorator,
            clock = clock,
        )
    }

    /**
     * Sets the display info that gives the size at which [setContent] plays the document, or clears
     * it when `null`. See [RemoteDocContentTester.setUpDisplayInfo].
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setUpDisplayInfo(remoteCreationDisplayInfo: RemoteCreationDisplayInfo? = null) {
        tester.setUpDisplayInfo(remoteCreationDisplayInfo)
    }

    /**
     * Decodes serialized Remote Compose [document] bytes and sets content on the host, using the
     * configuration set with [setUpPlayer]. If [setUpPlayer] has not been called, its defaults
     * apply. May only be called once per test.
     *
     * Invalid document headers, unsupported profile API levels, or operations unsupported by the
     * profile set with [setUpPlayer] throw an exception at decode time before composing content.
     *
     * @param document non-empty serialized Remote Compose document bytes
     * @throws IllegalStateException if content has already been set
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     * @throws RuntimeException if decoding [document] fails (for example, malformed bytes or
     *   operations unsupported by the profile)
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setContent(document: ByteArray) {
        tester.setContent(document)
    }

    /**
     * Sets [coreDocument] as the content of the test host, using the player and decorator set with
     * [setUpPlayer] and the display info set with [setUpDisplayInfo]. If [setUpPlayer] has not been
     * called, its defaults apply.
     *
     * [coreDocument] is already decoded, so the profile and the clock set with [setUpPlayer] are
     * not used.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setContent(coreDocument: CoreDocument) {
        tester.setContent(coreDocument)
    }

    /**
     * Sets [coreDocument] as the content of the test host.
     *
     * Uses only the given arguments, not the configuration of this scope.
     */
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
     * Uses only the given arguments, not the configuration of this scope.
     *
     * By default, the player fills the available bounds of its parent container. Supply
     * [playComposableWrapper] to constrain the player's size, apply modifiers (such as a background
     * color or padding), or provide `CompositionLocal` values around the player.
     *
     * Invalid document headers, unsupported [profile] API levels, or operations unsupported by
     * [profile] throw an exception at decode time before composing content.
     *
     * @sample androidx.compose.remote.testing.samples.RemoteDocumentComposeUiTestPlayComposableWrapperSample
     * @param document non-empty serialized Remote Compose document bytes
     * @param profile [RemoteProfile] configuring the buffer before decoding. Defaults to
     *   [RemoteProfile.AndroidX].
     * @param clock [RemoteClock] used by the decoded document during playback. Defaults to
     *   [RemoteClock.System].
     * @param playComposableWrapper optional wrapper composable invoked around the player content.
     *   Defaults to invoking the content directly.
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     * @throws RuntimeException if decoding [document] fails (for example, malformed bytes or
     *   operations unsupported by [profile])
     */
    public fun setContent(
        document: ByteArray,
        profile: RemoteProfile = RemoteProfile.AndroidX,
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
     * Uses only the given arguments, not the configuration of this scope.
     *
     * Invalid document headers, unsupported [profile] API levels, or operations unsupported by
     * [profile] throw an exception at decode time before composing content.
     *
     * @param document non-empty serialized Remote Compose document bytes
     * @param player [RemoteBaseDocContentTester.Player] used to render the decoded document;
     *   receives [Size.Zero] so sizing is controlled by the player or [playComposableWrapper]
     * @param profile [RemoteProfile] configuring the buffer before decoding. Defaults to
     *   [RemoteProfile.AndroidX].
     * @param clock [RemoteClock] used by the decoded document during playback. Defaults to
     *   [RemoteClock.System].
     * @param playComposableWrapper optional wrapper composable invoked around the player content.
     *   Defaults to invoking the content directly.
     * @throws IllegalArgumentException if [document] is empty or decodes to no operations
     * @throws RuntimeException if decoding [document] fails (for example, malformed bytes or
     *   operations unsupported by [profile])
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setContent(
        document: ByteArray,
        player: RemoteBaseDocContentTester.Player,
        profile: RemoteProfile = RemoteProfile.AndroidX,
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
 * Provides a Remote Compose document playback scope backed by an [AndroidComposeUiTest] hosting
 * [A].
 *
 * @param A activity type launched for the test
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AndroidRemoteDocumentComposeUiTest<A : ComponentActivity>
internal constructor(private val androidComposeTest: AndroidComposeUiTest<A>) :
    IdlingResourceOwner by androidComposeTest {

    internal val delegate: RemoteDocumentComposeUiTest =
        RemoteDocumentComposeUiTest(androidComposeTest)

    /** Returns the current activity instance, or `null` if none is available. */
    public val activity: A?
        get() = androidComposeTest.activity

    /** Configures how [setContent] decodes and plays serialized document bytes. */
    public fun setUpPlayer(
        profile: RemoteProfile = RemoteProfile.AndroidX,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        delegate.setUpPlayer(profile = profile, decorator = decorator, clock = clock)
    }

    /** Configures [setContent] to play the document with [player]. */
    public fun setUpPlayer(
        player: RemoteBaseDocContentTester.Player,
        profile: RemoteProfile = RemoteProfile.AndroidX,
        decorator: RemoteTestDecorator? = null,
        clock: RemoteClock = RemoteClock.System,
    ) {
        delegate.setUpPlayer(
            player = player,
            profile = profile,
            decorator = decorator,
            clock = clock,
        )
    }

    /**
     * Sets the display info that gives the size at which [setContent] plays the document, or clears
     * it when `null`.
     */
    public fun setUpDisplayInfo(remoteCreationDisplayInfo: RemoteCreationDisplayInfo? = null) {
        delegate.setUpDisplayInfo(remoteCreationDisplayInfo)
    }

    /**
     * Decodes serialized Remote Compose [document] bytes and sets content on the host, using the
     * configuration set with [setUpPlayer] and [setUpDisplayInfo].
     */
    public fun setContent(document: ByteArray) {
        delegate.setContent(document)
    }

    /**
     * Sets [coreDocument] as the content of the test host, using the configuration set with
     * [setUpPlayer] and [setUpDisplayInfo].
     */
    public fun setContent(coreDocument: CoreDocument) {
        delegate.setContent(coreDocument)
    }

    /** Sets [coreDocument] as the content of the test host. */
    public fun setContent(
        coreDocument: CoreDocument,
        player: RemoteBaseDocContentTester.Player = DefaultDocPlayer,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        delegate.setContent(
            coreDocument = coreDocument,
            player = player,
            size = size,
            playComposableWrapper = playComposableWrapper,
        )
    }

    /** Decodes serialized Remote Compose [document] bytes and sets content on the host. */
    public fun setContent(
        document: ByteArray,
        profile: RemoteProfile = RemoteProfile.AndroidX,
        clock: RemoteClock = RemoteClock.System,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        delegate.setContent(
            document = document,
            profile = profile,
            clock = clock,
            playComposableWrapper = playComposableWrapper,
        )
    }

    /** Decodes serialized Remote Compose [document] bytes and renders content with [player]. */
    public fun setContent(
        document: ByteArray,
        player: RemoteBaseDocContentTester.Player,
        profile: RemoteProfile = RemoteProfile.AndroidX,
        clock: RemoteClock = RemoteClock.System,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
    ) {
        delegate.setContent(
            document = document,
            player = player,
            profile = profile,
            clock = clock,
            playComposableWrapper = playComposableWrapper,
        )
    }
}

/**
 * Runs a Compose UI test with a [RemoteDocumentComposeUiTest] scope.
 *
 * @sample androidx.compose.remote.testing.samples.RunRemoteDocumentComposeUiTestSample
 * @param block suspendable test body executed with a [RemoteDocumentComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
public fun runRemoteDocumentComposeUiTest(
    block: suspend RemoteDocumentComposeUiTest.() -> Unit
): TestResult =
    runAndroidComposeUiTest(ComponentActivity::class.java) {
        RemoteDocumentComposeUiTest(this).block()
    }

/**
 * Runs a Compose UI test with a [RemoteDocumentComposeUiTest] scope configured via [config].
 *
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with a [RemoteDocumentComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun runRemoteDocumentComposeUiTest(
    config: ComposeUiTestConfig,
    block: suspend RemoteDocumentComposeUiTest.() -> Unit,
): TestResult =
    runAndroidComposeUiTest(ComponentActivity::class.java, config) {
        RemoteDocumentComposeUiTest(this).block()
    }

/**
 * Runs an Android Compose UI test with a custom activity and [AndroidRemoteDocumentComposeUiTest]
 * scope.
 *
 * @param A activity type to launch for the test
 * @param activityClass class of the activity to launch
 * @param block suspendable test body executed with an [AndroidRemoteDocumentComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <A : ComponentActivity> runAndroidRemoteDocumentComposeUiTest(
    activityClass: Class<A>,
    block: suspend AndroidRemoteDocumentComposeUiTest<A>.() -> Unit,
): TestResult =
    runAndroidComposeUiTest(activityClass) { AndroidRemoteDocumentComposeUiTest(this).block() }

/**
 * Runs an Android Compose UI test with a custom activity and [AndroidRemoteDocumentComposeUiTest]
 * scope configured via [config].
 *
 * @param A activity type to launch for the test
 * @param activityClass class of the activity to launch
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with an [AndroidRemoteDocumentComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <A : ComponentActivity> runAndroidRemoteDocumentComposeUiTest(
    activityClass: Class<A>,
    config: ComposeUiTestConfig,
    block: suspend AndroidRemoteDocumentComposeUiTest<A>.() -> Unit,
): TestResult =
    runAndroidComposeUiTest(activityClass, config) {
        AndroidRemoteDocumentComposeUiTest(this).block()
    }

/**
 * Runs an Android Compose UI test with a reified activity and [AndroidRemoteDocumentComposeUiTest]
 * scope.
 *
 * @param A activity type to launch for the test
 * @param block suspendable test body executed with an [AndroidRemoteDocumentComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified A : ComponentActivity> runAndroidRemoteDocumentComposeUiTest(
    noinline block: suspend AndroidRemoteDocumentComposeUiTest<A>.() -> Unit
): TestResult = runAndroidRemoteDocumentComposeUiTest(A::class.java, block)

/**
 * Runs an Android Compose UI test with a reified activity and [AndroidRemoteDocumentComposeUiTest]
 * scope configured via [config].
 *
 * @param A activity type to launch for the test
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with an [AndroidRemoteDocumentComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified A : ComponentActivity> runAndroidRemoteDocumentComposeUiTest(
    config: ComposeUiTestConfig,
    noinline block: suspend AndroidRemoteDocumentComposeUiTest<A>.() -> Unit,
): TestResult = runAndroidRemoteDocumentComposeUiTest(A::class.java, config, block)
