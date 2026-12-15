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
import androidx.collection.emptyIntSet
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.compose.capture.AndroidX
import androidx.compose.remote.creation.compose.capture.RemoteClock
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertFailsWith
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

    @Test
    fun setContent_withByteArray_capturesRootToImage() {
        val tester = RemoteDocContentTester(composeTestRule)
        val bytes =
            javaClass.classLoader!!.getResourceAsStream("screenshottest.rc")!!.use {
                it.readBytes()
            }

        tester.setContent(document = bytes) { content ->
            Box(modifier = Modifier.size(100.dp)) { content() }
        }

        val rootImage = tester.captureRootToImage()
        assertThat(rootImage.width).isEqualTo(100)
        assertThat(rootImage.height).isEqualTo(100)
    }

    @Test
    fun setContent_withByteArrayAndRemoteProfile_appliesWrapperAndCapturesRootToImage() = runTest {
        val tester = RemoteDocContentTester(composeTestRule)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val profile = RemoteProfile.AndroidX
        val captured =
            captureSingleRemoteDocument(
                context = context,
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160),
                profile = profile,
            ) {
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize().padding(20.rdp).background(Color.Red.rc)
                )
            }

        tester.setContent(document = captured.bytes, profile = profile) { content ->
            Box(modifier = Modifier.size(120.dp, 80.dp).background(Color.Blue)) { content() }
        }

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(120)
        assertThat(bitmap.height).isEqualTo(80)
        assertThat(bitmap.getPixel(5, 5)).isEqualTo(Color.Blue.toArgb())
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
    }

    @Test
    fun setContent_withDefaultWrapperAndCustomClock_rendersAndCapturesRootToImage() = runTest {
        val tester = RemoteDocContentTester(composeTestRule)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fixedClock =
            object : RemoteClock {
                override fun instant(): Instant = Instant.parse("2026-06-15T14:30:00Z")

                override fun nanoTime(): Long = 42_000_000L

                override val zone: ZoneId = ZoneOffset.UTC
            }
        var invokedMillis = 0L
        val trackingClock =
            object : RemoteClock by fixedClock {
                override fun instant(): Instant =
                    fixedClock.instant().also { invokedMillis = it.toEpochMilli() }
            }
        val captured =
            captureSingleRemoteDocument(
                context = context,
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 100, height = 100, densityDpi = 160),
                clock = fixedClock,
                profile = RemoteProfile.AndroidX,
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
            }

        tester.setContent(
            document = captured.bytes,
            profile = RemoteProfile.AndroidX,
            clock = trackingClock,
        )

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isGreaterThan(0)
        assertThat(bitmap.height).isGreaterThan(0)
        assertThat(invokedMillis).isEqualTo(Instant.parse("2026-06-15T14:30:00Z").toEpochMilli())
    }

    @Test
    fun setContent_withRestrictiveRemoteProfile_enforcesSupportedOperations() {
        val tester = RemoteDocContentTester(composeTestRule)
        val bytes =
            javaClass.classLoader!!.getResourceAsStream("screenshottest.rc")!!.use {
                it.readBytes()
            }
        val emptyOpsProfile = RemoteProfile(supportedOperations = emptyIntSet())

        val exception =
            assertFailsWith<RuntimeException> {
                tester.setContent(document = bytes, profile = emptyOpsProfile)
            }
        assertThat(exception).hasMessageThat().contains("Unknown operation encountered")
    }

    @Test
    fun setContent_withEmptyDocument_throwsIllegalArgumentException() {
        val tester = RemoteDocContentTester(composeTestRule)
        assertFailsWith<IllegalArgumentException> { tester.setContent(document = byteArrayOf()) }
    }

    @Test
    fun setContent_withInvalidHeaderVersion_throwsIllegalArgumentException() {
        val tester = RemoteDocContentTester(composeTestRule)
        // Operations.HEADER (0) followed by invalid major/minor version ints (mApiLevel == -1).
        val invalidHeaderBytes = byteArrayOf(0, 0, 0, 0, 99, 0, 0, 0, 0)
        assertFailsWith<IllegalArgumentException> {
            tester.setContent(document = invalidHeaderBytes)
        }
    }

    @Test
    fun setContent_withOnlyDocument_usesPlayerSetUp() = runTest {
        val tester = RemoteDocContentTester(composeTestRule)
        val bytes = captureRedBoxBytes()
        tester.setUpPlayer(
            decorator = { content -> Box(modifier = Modifier.size(100.dp, 60.dp)) { content() } }
        )

        tester.setContent(document = bytes)

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Red.toArgb())
    }

    @Test
    fun setContent_withMoreParameters_ignoresPlayerSetUp() = runTest {
        val tester = RemoteDocContentTester(composeTestRule)
        val bytes = captureRedBoxBytes()
        tester.setUpPlayer(profile = RemoteProfile(supportedOperations = emptyIntSet()))
        // The profile set above cannot decode the document.
        assertFailsWith<RuntimeException> { tester.setContent(document = bytes) }

        // The explicit clock selects the overload with more parameters.
        tester.setContent(document = bytes, clock = RemoteClock.System)

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Red.toArgb())
    }

    private suspend fun captureRedBoxBytes(): ByteArray =
        captureSingleRemoteDocument(
                context = ApplicationProvider.getApplicationContext<Context>(),
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160),
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
            }
            .bytes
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
    @Test
    fun remoteDocContentTester_withComposeUiTestAndByteArray_rendersAndCaptures() =
        runComposeUiTest {
            val tester = RemoteDocContentTester(this)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val captured =
                captureSingleRemoteDocument(
                    context = context,
                    creationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160),
                    profile = RemoteProfile.AndroidX,
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
                }

            tester.setContent(document = captured.bytes, profile = RemoteProfile.AndroidX) { content
                ->
                Box(modifier = Modifier.size(110.dp, 75.dp)) { content() }
            }

            val bitmap = tester.captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(110)
            assertThat(bitmap.height).isEqualTo(75)
            assertThat(bitmap.getPixel(55, 37)).isEqualTo(Color.Cyan.toArgb())
        }

    @Test
    fun remoteDocContentTester_withByteArrayAndCustomPlayer_invokesPlayer() = runComposeUiTest {
        val tester = RemoteDocContentTester(this)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val captured =
            captureSingleRemoteDocument(
                context = context,
                creationDisplayInfo =
                    RemoteCreationDisplayInfo(width = 80, height = 60, densityDpi = 160),
                profile = RemoteProfile.AndroidX,
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
            }
        var playedDoc: CoreDocument? = null
        val customPlayer =
            object : RemoteBaseDocContentTester.Player {
                @Composable
                override fun Play(coreDocument: CoreDocument, size: Size) {
                    playedDoc = coreDocument
                    Box(modifier = Modifier.size(80.dp, 60.dp).background(Color.Yellow))
                }
            }

        tester.setContent(
            document = captured.bytes,
            profile = RemoteProfile.AndroidX,
            player = customPlayer,
        )

        val bitmap = tester.captureRootToImage().asAndroidBitmap()
        assertThat(playedDoc).isNotNull()
        assertThat(bitmap.width).isEqualTo(80)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(40, 30)).isEqualTo(Color.Yellow.toArgb())
    }
}
