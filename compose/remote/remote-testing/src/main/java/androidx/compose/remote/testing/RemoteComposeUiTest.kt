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
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResourceOwner
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import kotlinx.coroutines.test.TestResult

/**
 * Provides a scope with Remote Compose content playback helpers.
 *
 * Call [setUpDisplayInfo] (and optionally [setUpCreation] and [setUpPlayer]) to configure the
 * scope, then call [setContent] with a composable instead of instantiating [RemoteContentTester]
 * manually:
 * ```
 * runRemoteComposeUiTest {
 *     setUpDisplayInfo(RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160))
 *     setUpCreation(profile = profile)
 *     setUpPlayer(player = player)
 *     setContent { RemoteBox(modifier = RemoteModifier.fillMaxSize()) }
 * }
 * ```
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public open class RemoteComposeUiTest internal constructor(composeTest: ComposeUiTest) {

    internal val tester: RemoteContentTester = RemoteContentTester(composeTest)

    /**
     * Sets the display info that [setContent] uses to capture the content and size the player.
     *
     * @param remoteCreationDisplayInfo display info used to capture the content and whose width and
     *   height in dp become the player size
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpDisplayInfo(remoteCreationDisplayInfo: RemoteCreationDisplayInfo) {
        tester.setUpDisplayInfo(remoteCreationDisplayInfo)
    }

    /**
     * Configures how [setContent] captures the content.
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
        tester.setUpCreation(
            profile = profile,
            writerEvents = writerEvents,
            clock = clock,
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
     * @param player [RemoteBaseContentTester.Player] used to render the captured document; receives
     *   the width and height in dp of the display info set with [setUpDisplayInfo]
     * @param composableWrapper wrapper composable invoked around the player content
     * @throws IllegalStateException if content has already been set
     */
    public fun setUpPlayer(
        player: RemoteBaseContentTester.Player = DefaultContentPlayer,
        composableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = { it() },
    ) {
        tester.setUpPlayer(player = player, composableWrapper = composableWrapper)
    }

    /**
     * Captures and plays [composable] as the content of the test host, using the configuration set
     * with [setUpDisplayInfo], [setUpCreation] and [setUpPlayer].
     *
     * @param composable Remote Compose content to capture and play
     * @throws IllegalStateException if [setUpDisplayInfo] has not been called
     */
    public fun setContent(composable: @RemoteComposable @Composable () -> Unit) {
        tester.setContent(composable)
    }
}

/**
 * Provides a [RemoteComposeUiTest] scope backed by an [AndroidComposeUiTest] hosting [A].
 *
 * @param A activity type launched for the test
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AndroidRemoteComposeUiTest<A : ComponentActivity>
internal constructor(private val androidComposeTest: AndroidComposeUiTest<A>) :
    RemoteComposeUiTest(androidComposeTest), IdlingResourceOwner by androidComposeTest {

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
public fun RemoteComposeUiTest.captureRootToImage(): ImageBitmap = tester.captureRootToImage()

/**
 * Runs a Compose UI test with a [RemoteComposeUiTest] scope.
 *
 * @param block suspendable test body executed with a [RemoteComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun runRemoteComposeUiTest(block: suspend RemoteComposeUiTest.() -> Unit): TestResult =
    runAndroidRemoteComposeUiTest(ComponentActivity::class.java, block)

/**
 * Runs a Compose UI test with a [RemoteComposeUiTest] scope configured via [config].
 *
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with a [RemoteComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun runRemoteComposeUiTest(
    config: ComposeUiTestConfig,
    block: suspend RemoteComposeUiTest.() -> Unit,
): TestResult = runAndroidRemoteComposeUiTest(ComponentActivity::class.java, config, block)

/**
 * Runs an Android Compose UI test with a custom activity and [AndroidRemoteComposeUiTest] scope.
 *
 * @param A activity type to launch for the test
 * @param activityClass class of the activity to launch
 * @param block suspendable test body executed with an [AndroidRemoteComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <A : ComponentActivity> runAndroidRemoteComposeUiTest(
    activityClass: Class<A>,
    block: suspend AndroidRemoteComposeUiTest<A>.() -> Unit,
): TestResult = runAndroidComposeUiTest(activityClass) { AndroidRemoteComposeUiTest(this).block() }

/**
 * Runs an Android Compose UI test with a custom activity and [AndroidRemoteComposeUiTest] scope
 * configured via [config].
 *
 * @param A activity type to launch for the test
 * @param activityClass class of the activity to launch
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with an [AndroidRemoteComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <A : ComponentActivity> runAndroidRemoteComposeUiTest(
    activityClass: Class<A>,
    config: ComposeUiTestConfig,
    block: suspend AndroidRemoteComposeUiTest<A>.() -> Unit,
): TestResult =
    runAndroidComposeUiTest(activityClass, config) { AndroidRemoteComposeUiTest(this).block() }

/**
 * Runs an Android Compose UI test with a reified activity and [AndroidRemoteComposeUiTest] scope.
 *
 * @param A activity type to launch for the test
 * @param block suspendable test body executed with an [AndroidRemoteComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified A : ComponentActivity> runAndroidRemoteComposeUiTest(
    noinline block: suspend AndroidRemoteComposeUiTest<A>.() -> Unit
): TestResult = runAndroidRemoteComposeUiTest(A::class.java, block)

/**
 * Runs an Android Compose UI test with a reified activity and [AndroidRemoteComposeUiTest] scope
 * configured via [config].
 *
 * @param A activity type to launch for the test
 * @param config configuration for the underlying Compose test environment
 * @param block suspendable test body executed with an [AndroidRemoteComposeUiTest] receiver
 * @return test result from the underlying [runAndroidComposeUiTest] invocation
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public inline fun <reified A : ComponentActivity> runAndroidRemoteComposeUiTest(
    config: ComposeUiTestConfig,
    noinline block: suspend AndroidRemoteComposeUiTest<A>.() -> Unit,
): TestResult = runAndroidRemoteComposeUiTest(A::class.java, config, block)
