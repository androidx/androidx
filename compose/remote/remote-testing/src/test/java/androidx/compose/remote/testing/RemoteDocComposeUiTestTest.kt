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

import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResource
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineName
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocComposeUiTestTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()

    @Test
    fun runRemoteDocComposeUiTest_rendersAndCaptures() = runRemoteDocComposeUiTest {
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
            }

        setContent(coreDocument = doc, size = Size(110f, 75f))

        val bitmap = captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(110)
        assertThat(bitmap.height).isEqualTo(75)
        assertThat(bitmap.getPixel(55, 37)).isEqualTo(Color.Cyan.toArgb())
    }

    @Test
    fun runRemoteDocComposeUiTest_withConfig_forwardsConfigAndCaptures() =
        runRemoteDocComposeUiTest(ComposeUiTestConfig(runTestContext = CoroutineName("custom"))) {
            assertThat(coroutineContext[CoroutineName]?.name).isEqualTo("custom")
            val doc =
                captureRule.captureDocument(
                    context = ApplicationProvider.getApplicationContext(),
                    creationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 90, height = 50, densityDpi = 160),
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Magenta.rc))
                }

            setContent(coreDocument = doc, size = Size(90f, 50f))

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(90)
            assertThat(bitmap.height).isEqualTo(50)
            assertThat(bitmap.getPixel(45, 25)).isEqualTo(Color.Magenta.toArgb())
        }

    @Test
    fun runAndroidRemoteDocComposeUiTest_reified_launchesCustomActivityAndCaptures() =
        runAndroidRemoteDocComposeUiTest<CustomTestActivity> {
            assertThat(activity).isInstanceOf(CustomTestActivity::class.java)
            val doc =
                captureRule.captureDocument(
                    context = ApplicationProvider.getApplicationContext(),
                    creationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160),
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
                }

            setContent(coreDocument = doc, size = Size(110f, 75f))

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(110)
            assertThat(bitmap.height).isEqualTo(75)
            assertThat(bitmap.getPixel(55, 37)).isEqualTo(Color.Green.toArgb())
        }

    @Test
    fun runAndroidRemoteDocComposeUiTest_activityClassWithConfig_forwardsConfigAndCaptures() =
        runAndroidRemoteDocComposeUiTest(
            activityClass = CustomTestActivity::class.java,
            config = ComposeUiTestConfig(runTestContext = CoroutineName("custom-android")),
        ) {
            assertThat(coroutineContext[CoroutineName]?.name).isEqualTo("custom-android")
            assertThat(activity).isInstanceOf(CustomTestActivity::class.java)
            val doc =
                captureRule.captureDocument(
                    context = ApplicationProvider.getApplicationContext(),
                    creationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 80, height = 50, densityDpi = 160),
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
                }

            setContent(coreDocument = doc, size = Size(80f, 50f))

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(80)
            assertThat(bitmap.height).isEqualTo(50)
            assertThat(bitmap.getPixel(40, 25)).isEqualTo(Color.Blue.toArgb())
        }

    @Test
    fun runAndroidRemoteDocComposeUiTest_supportsIdlingResources() =
        runAndroidRemoteDocComposeUiTest<CustomTestActivity> {
            var queried = false
            val resource =
                object : IdlingResource {
                    override val isIdleNow: Boolean
                        get() {
                            queried = true
                            return true
                        }
                }
            registerIdlingResource(resource)
            val doc =
                captureRule.captureDocument(
                    context = ApplicationProvider.getApplicationContext(),
                    creationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 40, height = 40, densityDpi = 160),
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
                }
            setContent(coreDocument = doc, size = Size(40f, 40f))
            captureRootToImage()
            assertThat(queried).isTrue()
            unregisterIdlingResource(resource)
        }
}
