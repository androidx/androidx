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
 * Call [setContent] with a [RemoteCreationDisplayInfo] instead of instantiating
 * [RemoteContentTester] manually.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public open class RemoteComposeUiTest internal constructor(composeTest: ComposeUiTest) {

    internal val tester: RemoteContentTester = RemoteContentTester(composeTest)

    /** Captures and plays [composable] as the content of the test host. */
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
        tester.setContent(
            remoteCreationDisplayInfo = remoteCreationDisplayInfo,
            profile = profile,
            writerEvents = writerEvents,
            clock = clock,
            creationComposableWrapper = creationComposableWrapper,
            onCoreDocumentCreated = onCoreDocumentCreated,
            player = player,
            playComposableWrapper = playComposableWrapper,
            composable = composable,
        )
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
