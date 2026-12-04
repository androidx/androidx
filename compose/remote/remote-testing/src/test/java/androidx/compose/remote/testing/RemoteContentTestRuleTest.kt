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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ComposeUiTestConfig
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteContentTestRuleTest {
    @get:Rule
    val remoteContentTestRule = RemoteContentTestRule(ComposeUiTestConfig(testTimeout = 30.seconds))

    @Test
    fun remoteContentTestRule_withComposeUiTestConfig_rendersAndCaptures() {
        remoteContentTestRule.setContent(
            RemoteCreationDisplayInfo(width = 100, height = 65, densityDpi = 160)
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
        }

        val bitmap = remoteContentTestRule.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(65)
        assertThat(bitmap.getPixel(50, 32)).isEqualTo(Color.Blue.toArgb())
    }
}
