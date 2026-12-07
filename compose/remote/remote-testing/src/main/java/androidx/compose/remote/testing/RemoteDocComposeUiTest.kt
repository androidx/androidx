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
 * Call [setContent] with a [CoreDocument] instead of instantiating [RemoteDocContentTester]
 * manually.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public open class RemoteDocComposeUiTest internal constructor(composeTest: ComposeUiTest) {

    internal val tester: RemoteDocContentTester = RemoteDocContentTester(composeTest)

    /** Sets [coreDocument] as the content of the test host. */
    public fun setContent(
        coreDocument: CoreDocument,
        player: RemoteBaseDocContentTester.Player = DefaultDocPlayer,
        size: Size,
    ) {
        tester.setContent(coreDocument = coreDocument, player = player, size = size)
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
