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

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.creation.compose.action.lambdaAction
import androidx.compose.remote.creation.compose.capture.LocalRemoteLayoutDirection
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.IdlingResource
import androidx.compose.ui.unit.LayoutDirection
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

    @Test
    fun setContent_withConfiguredPlayer_playsInsideThePlayerWrapper() = runRemoteComposeUiTest {
        var wrapperSeenByPlayer: String? = null
        setUpDisplayInfo(DISPLAY_INFO)
        setUpPlayer(
            player = RecordingPlayer { wrapperSeenByPlayer = LocalWrapperName.current },
            composableWrapper = { content ->
                CompositionLocalProvider(LocalWrapperName provides "player") { content() }
            },
        )

        setContent { GreenBox() }
        captureRootToImage()

        assertThat(wrapperSeenByPlayer).isEqualTo("player")
    }

    @Test
    fun setUpPlayer_calledAgain_replacesPreviousPlayerAndResetsOmittedParameters() =
        runRemoteComposeUiTest {
            var isFirstPlayerUsed = false
            var wrapperSeenBySecondPlayer: String? = null
            setUpDisplayInfo(DISPLAY_INFO)
            setUpPlayer(
                player = RecordingPlayer { isFirstPlayerUsed = true },
                composableWrapper = { content ->
                    CompositionLocalProvider(LocalWrapperName provides "first") { content() }
                },
            )
            setUpPlayer(
                player = RecordingPlayer { wrapperSeenBySecondPlayer = LocalWrapperName.current }
            )

            setContent { GreenBox() }
            captureRootToImage()

            assertThat(isFirstPlayerUsed).isFalse()
            assertThat(wrapperSeenBySecondPlayer).isEqualTo(NO_WRAPPER)
        }

    @Test
    fun setUpPlayer_calledAgainWithoutPlayer_revertsToDefaultPlayer() = runRemoteComposeUiTest {
        var isCustomPlayerUsed = false
        setUpDisplayInfo(DISPLAY_INFO)
        setUpPlayer(player = RecordingPlayer { isCustomPlayerUsed = true })
        setUpPlayer()

        setContent { GreenBox() }

        val bitmap = captureRootToImage().asAndroidBitmap()
        assertThat(isCustomPlayerUsed).isFalse()
        assertThat(bitmap.getPixel(60, 40)).isEqualTo(Color.Green.toArgb())
    }

    @Test
    fun setUpPlayer_afterSetContent_throwsIllegalStateException() = runRemoteComposeUiTest {
        setUpDisplayInfo(DISPLAY_INFO)
        setContent { GreenBox() }

        val exception = assertFailsWith<IllegalStateException> { setUpPlayer() }

        assertThat(exception).hasMessageThat().contains("setUpPlayer")
    }

    @Test
    fun setContent_withDisplayInfoArgumentAfterSetUpPlayer_throwsIllegalStateException() =
        runRemoteComposeUiTest {
            setUpPlayer()

            val exception =
                assertFailsWith<IllegalStateException> { setContent(DISPLAY_INFO) { GreenBox() } }

            assertThat(exception).hasMessageThat().contains("cannot be combined")
        }

    @Test
    fun setContent_withConfiguredCreation_usesProfileWriterEventsClockAndCallback() =
        runRemoteComposeUiTest {
            val writerEvents = RemoteWriterEvents()
            val clock = RecordingClock()
            var createdDocument: CoreDocument? = null
            var playedDocument: RecordedDocument? = null
            setUpDisplayInfo(DISPLAY_INFO)
            setUpCreation(
                profile = RcPlatformProfiles.ANDROIDX9,
                writerEvents = writerEvents,
                clock = clock,
                onCoreDocumentCreated = { createdDocument = it },
            )
            setUpPlayer(player = RecordingPlayer { playedDocument = it })

            setContent {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().clickable(lambdaAction {}))
            }
            captureRootToImage()

            assertThat(playedDocument?.profile).isSameInstanceAs(RcPlatformProfiles.ANDROIDX9)
            assertThat(writerEvents.lambdas.size).isEqualTo(1)
            assertThat(clock.isQueried).isTrue()
            assertThat(createdDocument).isNotNull()
        }

    @Test
    fun setContent_withConfiguredCreationWrapper_appliesItToTheCreationOnly() =
        runRemoteComposeUiTest {
            var layoutDirectionDuringCreation: RemoteLayoutDirection? = null
            var layoutDirectionDuringPlay: LayoutDirection? = null
            setUpDisplayInfo(DISPLAY_INFO)
            setUpCreation { content ->
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    content()
                }
            }
            setUpPlayer(
                player =
                    RecordingPlayer { layoutDirectionDuringPlay = LocalLayoutDirection.current }
            )

            setContent {
                layoutDirectionDuringCreation = LocalRemoteLayoutDirection.current
                GreenBox()
            }
            captureRootToImage()

            assertThat(layoutDirectionDuringCreation).isEqualTo(RemoteLayoutDirection.Rtl)
            assertThat(layoutDirectionDuringPlay).isEqualTo(LayoutDirection.Ltr)
        }

    @Test
    fun setUpCreation_calledAgain_resetsParametersThatAreLeftOut() = runRemoteComposeUiTest {
        val clock = RecordingClock()
        var isFirstCallbackInvoked = false
        setUpDisplayInfo(DISPLAY_INFO)
        setUpCreation(onCoreDocumentCreated = { isFirstCallbackInvoked = true })
        setUpCreation(clock = clock)

        setContent { GreenBox() }
        captureRootToImage()

        assertThat(clock.isQueried).isTrue()
        assertThat(isFirstCallbackInvoked).isFalse()
    }

    @Test
    fun setUpCreation_afterSetContent_throwsIllegalStateException() = runRemoteComposeUiTest {
        setUpDisplayInfo(DISPLAY_INFO)
        setContent { GreenBox() }

        val exception = assertFailsWith<IllegalStateException> { setUpCreation() }

        assertThat(exception).hasMessageThat().contains("setUpCreation")
    }

    @Test
    fun setContent_withDisplayInfoArgumentAfterSetUpCreation_throwsIllegalStateException() =
        runRemoteComposeUiTest {
            setUpCreation()

            val exception =
                assertFailsWith<IllegalStateException> { setContent(DISPLAY_INFO) { GreenBox() } }

            assertThat(exception).hasMessageThat().contains("cannot be combined")
        }

    companion object {
        private const val NO_WRAPPER = "none"
        private val DISPLAY_INFO =
            RemoteCreationDisplayInfo(width = 120, height = 80, densityDpi = 160)
        private val LocalWrapperName = compositionLocalOf { NO_WRAPPER }
    }
}

@RemoteComposable
@Composable
private fun GreenBox() {
    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc))
}

/** Plays like the default player and calls [onPlay] with every played document. */
private class RecordingPlayer(private val onPlay: @Composable (RecordedDocument) -> Unit) :
    RemoteBaseContentTester.Player {
    @Composable
    override fun Play(document: RecordedDocument, size: Size) {
        onPlay(document)
        DefaultContentPlayer.Play(document = document, size = size)
    }
}

/** A system clock that records whether its time has been read. */
private class RecordingClock : RemoteClock by RemoteClock.SYSTEM {
    var isQueried = false
        private set

    override fun millis(): Long = RemoteClock.SYSTEM.millis().also { isQueried = true }

    override fun nanoTime(): Long = RemoteClock.SYSTEM.nanoTime().also { isQueried = true }

    override fun snapshot(millis: Long?): RemoteClock.TimeSnapshot =
        RemoteClock.SYSTEM.snapshot(millis).also { isQueried = true }
}
