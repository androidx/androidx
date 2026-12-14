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
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteContentTesterTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()
    @get:Rule val composeTestRule = createComposeRule()

    private val contentTester = RemoteContentTester(composeTestRule)
    private val docTester = RemoteDocContentTester(composeTestRule)

    @Test
    fun remoteContentTester_withComposeTestRule_rendersAndCaptures() {
        contentTester.setContent(
            RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
        }

        val bitmap = contentTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
    }

    @Test
    fun sharedComposeTestRule_withDocTester_rendersAndCaptures() = runTest {
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 130, height = 90, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Yellow.rc))
            }

        docTester.setContent(coreDocument = doc, size = Size(130f, 90f))

        val bitmap = docTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(130)
        assertThat(bitmap.height).isEqualTo(90)
        assertThat(bitmap.getPixel(65, 45)).isEqualTo(Color.Yellow.toArgb())
    }

    @Test
    fun setContent_withConfiguredDisplayInfo_rendersAndCaptures() {
        contentTester.setUpDisplayInfo(
            RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        )

        contentTester.setContent {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
        }

        val bitmap = contentTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
    }

    @Test
    fun setContent_parameterizedAfterSetUpDisplayInfo_throwsIllegalStateException() {
        val displayInfo = RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        contentTester.setUpDisplayInfo(displayInfo)

        val exception =
            assertFailsWith<IllegalStateException> {
                contentTester.setContent(displayInfo) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("cannot be combined")
    }

    @Test
    fun setContent_parameterizedAfterSetUpPlayer_throwsIllegalStateException() {
        val displayInfo = RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        contentTester.setUpPlayer()

        val exception =
            assertFailsWith<IllegalStateException> {
                contentTester.setContent(displayInfo) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("cannot be combined")
    }

    @Test
    fun setContent_parameterizedAfterSetUpCreation_throwsIllegalStateException() {
        val displayInfo = RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        contentTester.setUpCreation()

        val exception =
            assertFailsWith<IllegalStateException> {
                contentTester.setContent(displayInfo) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("cannot be combined")
    }

    @Test
    fun setUpDisplayInfo_calledDuringSetContent_throwsIllegalStateException() {
        val displayInfo = RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        var callbackException: IllegalStateException? = null

        contentTester.setContent(
            remoteCreationDisplayInfo = displayInfo,
            onCoreDocumentCreated = {
                callbackException = assertFailsWith { contentTester.setUpDisplayInfo(displayInfo) }
            },
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
        }
        contentTester.captureRootToImage()

        assertThat(callbackException).hasMessageThat().contains("setUpDisplayInfo")
    }

    @Test
    @Config(qualifiers = "420dpi")
    fun setContent_withHighDensityDisplayInfo_playsAtLogicalDpSize() {
        contentTester.setContent(
            RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 420)
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
        }

        val bitmap = contentTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteContentTesterCustomActivityTest {
    @get:Rule val composeTestRule = createAndroidComposeRule<CustomTestActivity>()

    @Test
    fun remoteContentTester_withCustomActivityRule_rendersAndCaptures() {
        val tester = RemoteContentTester(composeTestRule)

        tester.setContent(RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Magenta.rc))
        }

        assertThat(composeTestRule.activity).isInstanceOf(CustomTestActivity::class.java)
        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Magenta.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteContentTesterV2Test {
    @Test
    fun remoteContentTester_withComposeUiTest_rendersAndCaptures() = runComposeUiTest {
        val tester = RemoteContentTester(this)

        tester.setContent(RemoteCreationDisplayInfo(width = 115, height = 75, densityDpi = 160)) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
        }

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(115)
        assertThat(bitmap.height).isEqualTo(75)
        assertThat(bitmap.getPixel(57, 37)).isEqualTo(Color.Green.toArgb())
    }
}
