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
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocContentTesterTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun remoteDocContentTester_withComposeTestRule_rendersAndCaptures() = runTest {
        val tester = RemoteDocContentTester(composeTestRule)
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
            }

        tester.setContent(coreDocument = doc, size = Size(120f, 80f))

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocContentTesterCustomActivityTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()
    @get:Rule val composeTestRule = createAndroidComposeRule<CustomTestActivity>()

    @Test
    fun remoteDocContentTester_withCustomActivityRule_rendersAndCaptures() = runTest {
        val tester = RemoteDocContentTester(composeTestRule)
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
            }

        tester.setContent(coreDocument = doc, size = Size(120f, 80f))

        assertThat(composeTestRule.activity).isInstanceOf(CustomTestActivity::class.java)
        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Green.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocContentTesterV2Test {
    @get:Rule val captureRule = RemoteCaptureTestRule()

    @Test
    fun remoteDocContentTester_withComposeUiTest_rendersAndCaptures() = runComposeUiTest {
        val tester = RemoteDocContentTester(this)
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
            }

        tester.setContent(coreDocument = doc, size = Size(110f, 75f))

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(110)
        assertThat(bitmap.height).isEqualTo(75)
        assertThat(bitmap.getPixel(55, 37)).isEqualTo(Color.Cyan.toArgb())
    }
}
