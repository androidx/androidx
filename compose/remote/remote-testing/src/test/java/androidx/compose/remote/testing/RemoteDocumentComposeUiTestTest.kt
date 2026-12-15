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
import androidx.compose.remote.core.Operations
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.operations.RootContentBehavior
import androidx.compose.remote.creation.CreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.AndroidX
import androidx.compose.remote.creation.compose.capture.Profile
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
        setUpDisplayInfo(RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160))

        setContent(doc)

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
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 90, height = 50, densityDpi = 160))

            setContent(doc)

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
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160))

            setContent(doc)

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
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 80, height = 50, densityDpi = 160))

            setContent(doc)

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
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 40, height = 40, densityDpi = 160))
            setContent(doc)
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
            setUpPlayer(
                profile = profile,
                decorator = { content ->
                    Box(modifier = Modifier.size(120.dp, 80.dp).background(Color.Blue)) {
                        content()
                    }
                },
                clock = trackingClock,
            )

            setContent(captured.bytes)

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
            setUpPlayer(profile = emptyOpsProfile)

            val exception =
                assertFailsWith<RuntimeException> { setContent(document = captured.bytes) }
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
            setUpPlayer(player = customPlayer, profile = RemoteProfile.AndroidX)

            setContent(captured.bytes)

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(playedDoc).isNotNull()
            assertThat(bitmap.width).isEqualTo(80)
            assertThat(bitmap.height).isEqualTo(60)
            assertThat(bitmap.getPixel(40, 30)).isEqualTo(Color.Yellow.toArgb())
        }

    @Test
    fun setContent_withoutSetUpPlayer_rejectsOperationOutsideAndroidXProfile() =
        runRemoteDocumentComposeUiTest {
            val bytes = createDeprecatedOperationBytes()

            val exception = assertFailsWith<RuntimeException> { setContent(bytes) }

            assertThat(exception)
                .hasMessageThat()
                .contains("Unknown operation encountered ${Operations.ROOT_CONTENT_BEHAVIOR}")
            assertThat(
                    decodeNonEmptyDocument(
                            document = bytes,
                            profile = null,
                            clock = RemoteClock.System,
                        )
                        .operations
                )
                .isNotEmpty()
        }

    @Test
    fun setUpPlayer_calledAgain_resetsParametersThatAreLeftOut() = runRemoteDocumentComposeUiTest {
        val firstClock = TrackingClock()
        var isFirstWrapperUsed = false
        setUpPlayer(
            profile = PROFILE_WITHOUT_OPERATIONS,
            decorator = { content ->
                isFirstWrapperUsed = true
                content()
            },
            clock = firstClock,
        )
        setUpPlayer()

        setContent(captureRedBoxBytes())

        val bitmap = captureRootToImage().asAndroidBitmap()
        assertThat(firstClock.isQueried).isFalse()
        assertThat(isFirstWrapperUsed).isFalse()
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Red.toArgb())
    }

    @Test
    fun setUpPlayer_afterSetContent_throwsIllegalStateException() = runRemoteDocumentComposeUiTest {
        setContent(captureRedBoxBytes())

        val exception = assertFailsWith<IllegalStateException> { setUpPlayer() }

        assertThat(exception).hasMessageThat().contains("setUpPlayer")
    }

    @Test
    fun setUpPlayer_afterSetContentWithCoreDocument_throwsIllegalStateException() =
        runRemoteDocumentComposeUiTest {
            setContent(captureRedBoxDocument())

            val exception = assertFailsWith<IllegalStateException> { setUpPlayer() }

            assertThat(exception).hasMessageThat().contains("setUpPlayer")
        }

    @Test
    fun setContent_afterFailedDecode_usesPlayerConfiguredAfterwards() =
        runRemoteDocumentComposeUiTest {
            val bytes = captureRedBoxBytes()
            setUpPlayer(profile = PROFILE_WITHOUT_OPERATIONS)
            assertFailsWith<RuntimeException> { setContent(bytes) }
            setUpPlayer(
                decorator = { content ->
                    Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
                }
            )

            setContent(bytes)

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
        }

    @Test
    fun runAndroidRemoteDocumentComposeUiTest_withConfiguredPlayer_usesClockAndWrapper() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
            val clock = TrackingClock()
            setUpPlayer(
                decorator = { content ->
                    Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
                },
                clock = clock,
            )

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(clock.isQueried).isTrue()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
        }

    @Test
    fun runAndroidRemoteDocumentComposeUiTest_withIncompatibleProfile_throwsRuntimeException() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
            val bytes = captureRedBoxBytes()
            setUpPlayer(profile = PROFILE_WITHOUT_OPERATIONS)

            val exception = assertFailsWith<RuntimeException> { setContent(bytes) }

            assertThat(exception).hasMessageThat().contains("Unknown operation encountered")
        }

    @Test
    fun setContent_withConfiguredCustomPlayer_usesPlayerClockAndWrapper() =
        runRemoteDocumentComposeUiTest {
            val clock = TrackingClock()
            var playedSize: Size? = null
            setUpPlayer(
                player = RecordingDocPlayer { size -> playedSize = size },
                decorator = { content ->
                    Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
                },
                clock = clock,
            )

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(playedSize).isEqualTo(Size.Zero)
            assertThat(clock.isQueried).isTrue()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
        }

    @Test
    fun setContent_withCustomPlayerAndIncompatibleProfile_throwsRuntimeException() =
        runRemoteDocumentComposeUiTest {
            val bytes = captureRedBoxBytes()
            setUpPlayer(player = RecordingDocPlayer {}, profile = PROFILE_WITHOUT_OPERATIONS)

            val exception = assertFailsWith<RuntimeException> { setContent(bytes) }

            assertThat(exception).hasMessageThat().contains("Unknown operation encountered")
        }

    @Test
    fun setUpPlayer_calledAgainWithoutPlayer_playsWithTheDefaultPlayer() =
        runRemoteDocumentComposeUiTest {
            var isCustomPlayerUsed = false
            setUpPlayer(player = RecordingDocPlayer { isCustomPlayerUsed = true })
            setUpPlayer()

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(isCustomPlayerUsed).isFalse()
            assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun setUpPlayer_withPlayerAfterSetContent_throwsIllegalStateException() =
        runRemoteDocumentComposeUiTest {
            setContent(captureRedBoxBytes())

            val exception =
                assertFailsWith<IllegalStateException> {
                    setUpPlayer(player = RecordingDocPlayer {})
                }

            assertThat(exception).hasMessageThat().contains("setUpPlayer")
        }

    @Test
    fun runAndroidRemoteDocumentComposeUiTest_withCustomPlayer_usesPlayerClockAndWrapper() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
            val clock = TrackingClock()
            var isPlayerUsed = false
            setUpPlayer(
                player = RecordingDocPlayer { isPlayerUsed = true },
                decorator = { content ->
                    Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
                },
                clock = clock,
            )

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(isPlayerUsed).isTrue()
            assertThat(clock.isQueried).isTrue()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
        }

    @Test
    fun runAndroidRemoteDocumentComposeUiTest_withCustomPlayerAndIncompatibleProfile_throws() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
            val bytes = captureRedBoxBytes()
            setUpPlayer(player = RecordingDocPlayer {}, profile = PROFILE_WITHOUT_OPERATIONS)

            val exception = assertFailsWith<RuntimeException> { setContent(bytes) }

            assertThat(exception).hasMessageThat().contains("Unknown operation encountered")
        }

    @Test
    fun setContent_withDisplayInfo_playsAtItsSize() = runRemoteDocumentComposeUiTest {
        setUpDisplayInfo(RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160))

        setContent(captureRedBoxBytes())

        val bitmap = captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(110)
        assertThat(bitmap.height).isEqualTo(75)
        assertThat(bitmap.getPixel(55, 37)).isEqualTo(Color.Red.toArgb())
    }

    @Test
    @Config(qualifiers = "xhdpi")
    fun setContent_withHighDensityDisplayInfo_playsAtLogicalDpSize() =
        runRemoteDocumentComposeUiTest {
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 220, height = 150, densityDpi = 320))

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(220)
            assertThat(bitmap.height).isEqualTo(150)
            assertThat(bitmap.getPixel(110, 75)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun setContent_withDisplayInfoAndCustomPlayer_passesItsSizeToThePlayer() =
        runRemoteDocumentComposeUiTest {
            var playedSize: Size? = null
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 220, height = 150, densityDpi = 320))
            setUpPlayer(player = RecordingDocPlayer { size -> playedSize = size })

            setContent(captureRedBoxBytes())
            captureRootToImage()

            assertThat(playedSize).isEqualTo(Size(110f, 75f))
        }

    @Test
    fun setUpDisplayInfo_calledWithoutArguments_revertsToFillingContainer() =
        runRemoteDocumentComposeUiTest {
            setUpPlayer(
                decorator = { content ->
                    Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
                }
            )
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 40, height = 30, densityDpi = 160))
            setUpDisplayInfo()

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
            assertThat(bitmap.getPixel(80, 50)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun setUpDisplayInfo_afterSetContent_throwsIllegalStateException() =
        runRemoteDocumentComposeUiTest {
            setContent(captureRedBoxBytes())

            val exception =
                assertFailsWith<IllegalStateException> { setUpDisplayInfo(DISPLAY_INFO) }

            assertThat(exception).hasMessageThat().contains("setUpDisplayInfo")
        }

    @Test
    fun runAndroidRemoteDocumentComposeUiTest_withDisplayInfo_playsAtItsSize() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160))

            setContent(captureRedBoxBytes())

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(110)
            assertThat(bitmap.height).isEqualTo(75)
        }

    @Test
    fun setContent_withCoreDocumentAndDisplayInfo_playsAtItsSize() =
        runRemoteDocumentComposeUiTest {
            val doc = captureRedBoxDocument()
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160))

            setContent(doc)

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(110)
            assertThat(bitmap.height).isEqualTo(75)
            assertThat(bitmap.getPixel(55, 37)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun setContent_withCoreDocumentWithoutDisplayInfo_fillsTheContainer() =
        runRemoteDocumentComposeUiTest {
            val doc = captureRedBoxDocument()
            setUpPlayer(
                decorator = { content ->
                    Box(modifier = Modifier.size(100.dp, 60.dp)) { content() }
                }
            )

            setContent(doc)

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(100)
            assertThat(bitmap.height).isEqualTo(60)
            assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun setContent_withCoreDocumentAndCustomPlayer_usesThePlayer() =
        runRemoteDocumentComposeUiTest {
            var isPlayerUsed = false
            val doc = captureRedBoxDocument()
            setUpPlayer(player = RecordingDocPlayer { isPlayerUsed = true })

            setContent(doc)
            captureRootToImage()

            assertThat(isPlayerUsed).isTrue()
        }

    @Test
    fun setContent_withCoreDocument_ignoresProfileAndClockFromSetUpPlayer() =
        runRemoteDocumentComposeUiTest {
            val clock = TrackingClock()
            val doc = captureRedBoxDocument()
            setUpPlayer(profile = PROFILE_WITHOUT_OPERATIONS, clock = clock)

            setContent(doc)

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(clock.isQueried).isFalse()
            assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun runAndroidRemoteDocumentComposeUiTest_withCoreDocumentAndDisplayInfo_playsAtItsSize() =
        runAndroidRemoteDocumentComposeUiTest<CustomTestActivity> {
            val doc = captureRedBoxDocument()
            setUpDisplayInfo(RemoteCreationDisplayInfo(width = 110, height = 75, densityDpi = 160))

            setContent(doc)

            val bitmap = captureRootToImage().asAndroidBitmap()
            assertThat(bitmap.width).isEqualTo(110)
            assertThat(bitmap.height).isEqualTo(75)
        }

    private suspend fun captureRedBoxBytes(): ByteArray =
        captureSingleRemoteDocument(
                context = ApplicationProvider.getApplicationContext<Context>(),
                creationDisplayInfo = DISPLAY_INFO,
            ) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
            }
            .bytes

    private suspend fun captureRedBoxDocument(): CoreDocument =
        captureRule.captureDocument(
            context = ApplicationProvider.getApplicationContext(),
            creationDisplayInfo = DISPLAY_INFO,
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc))
        }

    private fun createDeprecatedOperationBytes(): ByteArray {
        val profile =
            Profile(profileFlags = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_DEPRECATED)
        val writer = profile.create(CreationDisplayInfo(120, 80, 160), null)
        writer.setRootContentBehavior(
            RootContentBehavior.NONE,
            RootContentBehavior.ALIGNMENT_CENTER,
            RootContentBehavior.SIZING_SCALE,
            RootContentBehavior.SCALE_FILL_BOUNDS,
        )
        return writer.encodeToByteArray()
    }

    companion object {
        private val DISPLAY_INFO =
            RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        private val PROFILE_WITHOUT_OPERATIONS = RemoteProfile(supportedOperations = emptyIntSet())
    }
}

/** A system clock that records whether its time has been read. */
private class TrackingClock : RemoteClock by RemoteClock.System {
    var isQueried = false
        private set

    override fun instant(): Instant = RemoteClock.System.instant().also { isQueried = true }

    override fun nanoTime(): Long = RemoteClock.System.nanoTime().also { isQueried = true }
}

/** Fills its container and calls [onPlay] with the size that it is asked to play at. */
private class RecordingDocPlayer(private val onPlay: (Size) -> Unit) :
    RemoteBaseDocContentTester.Player {
    @Composable
    override fun Play(coreDocument: CoreDocument, size: Size) {
        onPlay(size)
        FillContainerDocPlayer.Play(coreDocument = coreDocument, size = size)
    }
}
