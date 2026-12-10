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
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResource
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.coroutineContext
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineName
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeUiTestTest {

    @Test
    fun runRemoteComposeUiTest_rendersAndCaptures() = runRemoteComposeUiTest {
        setContent(RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
        }

        val bitmap = captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Green.toArgb())
    }

    @Test
    fun runRemoteComposeUiTest_withConfig_forwardsConfigAndCaptures() =
        runRemoteComposeUiTest(ComposeUiTestConfig(runTestContext = CoroutineName("custom"))) {
            assertThat(coroutineContext[CoroutineName]?.name).isEqualTo("custom")
            setContent(RemoteCreationDisplayInfo(width = 100, height = 60, densityDpi = 160)) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
            }

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
            assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Blue.toArgb())
        }

    @Test
    fun runAndroidRemoteComposeUiTest_reified_launchesCustomActivityAndCaptures() =
        runAndroidRemoteComposeUiTest<CustomTestActivity> {
            assertThat(activity).isInstanceOf(CustomTestActivity::class.java)
            setContent(RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
            }

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(120)
            assertThat(bitmap.height).isEqualTo(80)
            assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun runAndroidRemoteComposeUiTest_activityClassWithConfig_forwardsConfigAndCaptures() =
        runAndroidRemoteComposeUiTest(
            activityClass = CustomTestActivity::class.java,
            config = ComposeUiTestConfig(runTestContext = CoroutineName("custom-android")),
        ) {
            assertThat(coroutineContext[CoroutineName]?.name).isEqualTo("custom-android")
            assertThat(activity).isInstanceOf(CustomTestActivity::class.java)
            setContent(RemoteCreationDisplayInfo(width = 90, height = 60, densityDpi = 160)) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Yellow.rc))
            }

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(90)
            assertThat(bitmap.height).isEqualTo(60)
            assertThat(bitmap.getPixel(45, 30)).isEqualTo(Color.Yellow.toArgb())
        }

    @Test
    fun runAndroidRemoteComposeUiTest_supportsIdlingResources() =
        runAndroidRemoteComposeUiTest<CustomTestActivity> {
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
            setContent(RemoteCreationDisplayInfo(width = 40, height = 40, densityDpi = 160)) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
            }
            captureRootToImage()
            assertThat(queried).isTrue()
            unregisterIdlingResource(resource)
        }

    @Test
    fun setContent_withConfiguredDisplayInfo_rendersAndCaptures() = runRemoteComposeUiTest {
        setUpDisplayInfo(RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160))

        setContent { GreenBox() }

        val bitmap = captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Green.toArgb())
    }

    @Test
    fun setContent_withoutDisplayInfo_throwsIllegalStateException() = runRemoteComposeUiTest {
        val exception = assertFailsWith<IllegalStateException> { setContent { GreenBox() } }

        assertThat(exception).hasMessageThat().contains("setUpDisplayInfo")
    }

    @Test
    fun setContent_afterFailingWithoutDisplayInfo_rendersOnceDisplayInfoIsSet() =
        runRemoteComposeUiTest {
            assertFailsWith<IllegalStateException> { setContent { GreenBox() } }
            setUpDisplayInfo(DISPLAY_INFO)

            setContent { GreenBox() }

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Green.toArgb())
        }

    @Test
    fun setContent_withDisplayInfoArgumentAfterSetUpDisplayInfo_throwsIllegalStateException() =
        runRemoteComposeUiTest {
            setUpDisplayInfo(DISPLAY_INFO)

            val exception =
                assertFailsWith<IllegalStateException> { setContent(DISPLAY_INFO) { GreenBox() } }

            assertThat(exception).hasMessageThat().contains("cannot be combined")
        }

    @Test
    fun setContent_afterRejectedDisplayInfoArgument_usesDisplayInfoSetAfterwards() =
        runRemoteComposeUiTest {
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 40, height = 40, densityDpi = 160))
            assertFailsWith<IllegalStateException> {
                setContent(RemoteCreationDisplayInfo(width = 60, height = 60, densityDpi = 160)) {
                    GreenBox()
                }
            }
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160))

            setContent { GreenBox() }

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(120)
        }

    @Test
    fun setUpDisplayInfo_afterSetContent_throwsIllegalStateException() = runRemoteComposeUiTest {
        setUpDisplayInfo(DISPLAY_INFO)
        setContent { GreenBox() }

        val exception = assertFailsWith<IllegalStateException> { setUpDisplayInfo(DISPLAY_INFO) }

        assertThat(exception).hasMessageThat().contains("setUpDisplayInfo")
    }

    @Test
    fun setUpDisplayInfo_afterSetContentWithDisplayInfoArgument_throwsIllegalStateException() =
        runRemoteComposeUiTest {
            setContent(DISPLAY_INFO) { GreenBox() }

            val exception =
                assertFailsWith<IllegalStateException> { setUpDisplayInfo(DISPLAY_INFO) }

            assertThat(exception).hasMessageThat().contains("setUpDisplayInfo")
        }

    companion object {
        private val DISPLAY_INFO =
            RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
    }
}

@RemoteComposable
@Composable
private fun GreenBox() {
    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
}
