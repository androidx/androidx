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

import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteBaseContentTesterTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun remoteBaseContentTester_withComposeTestRule_rendersAndCaptures() {
        val baseTester = RemoteBaseContentTester(composeTestRule)

        baseTester.setContent(
            creation =
                DefaultContentCreation(
                    remoteCreationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 100, height = 60, densityDpi = 160),
                    profile = RcPlatformProfiles.ANDROIDX,
                    writerEvents = RemoteWriterEvents(),
                    clock = RemoteClock.SYSTEM,
                ),
            player = DefaultContentPlayer,
            size = Size(100f, 60f),
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
        }

        val bitmap = baseTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Cyan.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteBaseContentTesterCustomActivityTest {
    @get:Rule val composeTestRule = createAndroidComposeRule<CustomTestActivity>()

    @Test
    fun remoteBaseContentTester_withCustomActivityRule_rendersAndCaptures() {
        val baseTester = RemoteBaseContentTester(composeTestRule)

        baseTester.setContent(
            creation =
                DefaultContentCreation(
                    remoteCreationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 100, height = 60, densityDpi = 160),
                    profile = RcPlatformProfiles.ANDROIDX,
                    writerEvents = RemoteWriterEvents(),
                    clock = RemoteClock.SYSTEM,
                ),
            player = DefaultContentPlayer,
            size = Size(100f, 60f),
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
        }

        assertThat(composeTestRule.activity).isInstanceOf(CustomTestActivity::class.java)
        val bitmap = baseTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Red.toArgb())
    }
}
