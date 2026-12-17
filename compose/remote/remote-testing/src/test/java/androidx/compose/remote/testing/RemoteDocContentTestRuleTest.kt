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

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.creation.compose.capture.AndroidX
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteProfile
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocContentTestRuleTest {
    @get:Rule val remoteDocContentTestRule = RemoteDocContentTestRule()

    @Test
    fun setContent_withByteArrayAndRemoteProfile_delegatesToTester() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val captured =
            captureSingleRemoteDocument(
                context = context,
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160),
                profile = RemoteProfile.AndroidX,
            ) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize().padding(20.rdp).background(Color.Red.rc)
                )
            }

        remoteDocContentTestRule.setContent(
            document = captured.bytes,
            profile = RemoteProfile.AndroidX,
        ) { content ->
            Box(modifier = Modifier.size(120.dp, 80.dp).background(Color.Blue)) { content() }
        }

        val bitmap = remoteDocContentTestRule.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(5, 5)).isEqualTo(Color.Blue.toArgb())
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocContentTestRuleConfigTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()
    @get:Rule
    val remoteDocContentTestRule =
        RemoteDocContentTestRule(ComposeUiTestConfig(testTimeout = 30.seconds))

    @Test
    fun remoteDocContentTestRule_withComposeUiTestConfig_rendersAndCaptures() = runTest {
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 100, height = 60, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Magenta.rc))
            }

        remoteDocContentTestRule.setContent(coreDocument = doc, size = Size(100f, 60f))

        val bitmap = remoteDocContentTestRule.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Magenta.toArgb())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocContentTestRuleRepeatTest {
    private val remoteDocContentTestRule = RemoteDocContentTestRule()
    private var iterations = 0

    @get:Rule
    val ruleChain: RuleChain =
        RuleChain.outerRule(RepeatTwiceRule()).around(remoteDocContentTestRule)

    @Test
    fun remoteDocContentTestRule_repeatedByOuterRule_rendersAcrossIterations() = runTest {
        iterations++
        val color = if (iterations == 1) Color.Red else Color.Green
        val captured =
            captureSingleRemoteDocument(
                context = ApplicationProvider.getApplicationContext<Context>(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 100, height = 60, densityDpi = 160),
                profile = RemoteProfile.AndroidX,
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(color.rc))
            }

        remoteDocContentTestRule.setContent(
            document = captured.bytes,
            profile = RemoteProfile.AndroidX,
        ) { content ->
            Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
        }

        val bitmap = remoteDocContentTestRule.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(50, 30)).isEqualTo(color.toArgb())
    }

    private class RepeatTwiceRule : TestRule {
        override fun apply(base: Statement, description: Description): Statement =
            object : Statement() {
                override fun evaluate() {
                    repeat(2) { base.evaluate() }
                }
            }
    }
}
