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
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResource
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.coroutineContext
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineName
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteDocumentComposeUiTestTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()

    @Test
    fun runRemoteDocumentComposeUiTest_rendersAndCaptures() = runRemoteDocumentComposeUiTest {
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
    fun runRemoteDocumentComposeUiTest_withConfig_forwardsConfigAndCaptures() =
        runRemoteDocumentComposeUiTest(
            ComposeUiTestConfig(runTestContext = CoroutineName("custom"))
        ) {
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
    fun runAndroidRemoteDocumentComposeUiTest_reified_launchesCustomActivityAndCaptures() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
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
    fun runAndroidRemoteDocumentComposeUiTest_activityClassWithConfig_forwardsConfigAndCaptures() =
        runAndroidRemoteDocumentComposeUiTest(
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
    fun runAndroidRemoteDocumentComposeUiTest_supportsIdlingResources() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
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

    @Test
    fun runRemoteDocumentComposeUiTest_withByteArrayAndProfile_appliesWrapperAndCaptures() =
        runRemoteDocumentComposeUiTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val profile = RemoteProfile.AndroidX
            val fixedClock =
                object : RemoteClock {
                    override fun instant(): Instant = Instant.parse("2026-06-15T14:30:00Z")

                    override fun nanoTime(): Long = 42_000_000L

                    override val zone: ZoneId = ZoneOffset.UTC
                }
            var clockQueried = false
            val trackingClock =
                object : RemoteClock by fixedClock {
                    override fun instant(): Instant =
                        fixedClock.instant().also { clockQueried = true }
                }
            val captured =
                captureSingleRemoteDocument(
                    context = context,
                    creationDisplayInfo =
                        RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160),
                    clock = fixedClock,
                    profile = profile,
                ) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.fillMaxSize().padding(20.rdp).background(Color.Red.rc)
                    )
                }

            setContent(document = captured.bytes, profile = profile, clock = trackingClock) {
                content ->
                Box(modifier = Modifier.size(120.dp, 80.dp).background(Color.Blue)) { content() }
            }

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(clockQueried).isTrue()
            assertThat(bitmap.width).isEqualTo(120)
            assertThat(bitmap.height).isEqualTo(80)
            assertThat(bitmap.getPixel(5, 5)).isEqualTo(Color.Blue.toArgb())
            assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun runRemoteDocumentComposeUiTest_withEmptyByteArray_throwsIllegalArgumentException() =
        runRemoteDocumentComposeUiTest {
            assertFailsWith<IllegalArgumentException> { setContent(document = byteArrayOf()) }
        }

    @Test
    fun runRemoteDocumentComposeUiTest_withIncompatibleProfile_throwsRuntimeException() =
        runRemoteDocumentComposeUiTest {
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
            val emptyOpsProfile = RemoteProfile(supportedOperations = emptyIntSet())

            val exception =
                assertFailsWith<RuntimeException> {
                    setContent(document = captured.bytes, profile = emptyOpsProfile)
                }
            assertThat(exception).hasMessageThat().contains("Unknown operation encountered")
        }

    @Test
    fun runRemoteDocumentComposeUiTest_withByteArrayAndCustomPlayer_invokesPlayer() =
        runRemoteDocumentComposeUiTest {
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

            setContent(
                document = captured.bytes,
                player = customPlayer,
                profile = RemoteProfile.AndroidX,
            )

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(playedDoc).isNotNull()
            assertThat(bitmap.width).isEqualTo(80)
            assertThat(bitmap.height).isEqualTo(60)
            assertThat(bitmap.getPixel(40, 30)).isEqualTo(Color.Yellow.toArgb())
        }
}
