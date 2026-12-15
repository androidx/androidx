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
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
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
class RemoteBaseDocContentTesterTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun remoteBaseDocContentTester_withComposeTestRule_rendersAndCaptures() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val displayInfo = RemoteCreationDisplayInfo(width = 100, height = 70, densityDpi = 160)
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo = displayInfo,
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
            }
        tester.setUpDisplayInfo(displayInfo)
        tester.setUpPlayer(player = DefaultDocPlayer)

        tester.setContent(doc)

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(70)
        assertThat(bitmap.getPixel(50, 35)).isEqualTo(Color.Blue.toArgb())
    }

    @Test
    fun setContent_withDocumentWithoutSetUpPlayer_throwsIllegalStateException() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val bytes = captureBlueBoxBytes()

        val exception = assertFailsWith<IllegalStateException> { tester.setContent(bytes) }

        assertThat(exception).hasMessageThat().contains("setUpPlayer")
    }

    @Test
    fun setContent_withDocumentAfterSetUpPlayer_usesConfiguredPlayer() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val bytes = captureBlueBoxBytes()
        var playedSize: Size? = null
        val player =
            object : RemoteBaseDocContentTester.Player {
                @Composable
                override fun Play(coreDocument: CoreDocument, size: Size) {
                    playedSize = size
                    Box(modifier = Modifier.size(80.dp, 60.dp).background(Color.Green))
                }
            }
        tester.setUpPlayer(player = player)

        tester.setContent(bytes)

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(playedSize).isEqualTo(Size.Zero)
        assertThat(bitmap.width).isEqualTo(80)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(40, 30)).isEqualTo(Color.Green.toArgb())
    }

    @Test
    fun setUpPlayer_calledDuringSetContent_throwsIllegalStateException() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val bytes = captureBlueBoxBytes()
        var callbackException: IllegalStateException? = null
        val player =
            object : RemoteBaseDocContentTester.Player {
                @Composable
                override fun Play(coreDocument: CoreDocument, size: Size) {
                    Box(modifier = Modifier.size(80.dp, 60.dp).background(Color.Green))
                }
            }
        tester.setUpPlayer(
            player = player,
            decorator = { content ->
                callbackException = assertFailsWith { tester.setUpPlayer(player = player) }
                content()
            },
        )

        tester.setContent(bytes)
        tester.captureRootToImage()

        assertThat(callbackException).hasMessageThat().contains("setUpPlayer")
    }

    @Test
    fun setContent_withDisplayInfoWithoutSetUpPlayer_throwsIllegalStateException() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val bytes = captureBlueBoxBytes()
        tester.setUpDisplayInfo(
            RemoteCreationDisplayInfo(width = 100, height = 70, densityDpi = 160)
        )

        val exception = assertFailsWith<IllegalStateException> { tester.setContent(bytes) }

        assertThat(exception).hasMessageThat().contains("setUpPlayer")
    }

    @Test
    fun setContent_withCoreDocumentWithoutSetUpPlayer_throwsIllegalStateException() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 100, height = 70, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
            }

        val exception = assertFailsWith<IllegalStateException> { tester.setContent(doc) }

        assertThat(exception).hasMessageThat().contains("setUpPlayer")
    }

    private suspend fun captureBlueBoxBytes(): ByteArray =
        captureSingleRemoteDocument(
                context = ApplicationProvider.getApplicationContext<Context>(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 100, height = 70, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc))
            }
            .bytes
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteBaseDocContentTesterCustomActivityTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()
    @get:Rule val composeTestRule = createAndroidComposeRule<CustomTestActivity>()

    @Test
    fun remoteBaseDocContentTester_withCustomActivityRule_rendersAndCaptures() = runTest {
        val tester = RemoteBaseDocContentTester(composeTestRule)
        val displayInfo = RemoteCreationDisplayInfo(width = 100, height = 70, densityDpi = 160)
        val doc =
            captureRule.captureDocument(
                context = ApplicationProvider.getApplicationContext(),
                creationDisplayInfo = displayInfo,
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Yellow.rc))
            }
        tester.setUpDisplayInfo(displayInfo)
        tester.setUpPlayer(player = DefaultDocPlayer)

        tester.setContent(doc)

        assertThat(composeTestRule.activity).isInstanceOf(CustomTestActivity::class.java)
        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(70)
        assertThat(bitmap.getPixel(50, 35)).isEqualTo(Color.Yellow.toArgb())
    }
}
