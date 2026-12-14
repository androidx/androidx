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
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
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

    @Test
    fun setContent_withConfiguredSizeCreationAndPlayer_rendersAndCaptures() {
        val baseTester = RemoteBaseContentTester(composeTestRule)
        baseTester.setUpSize(SIZE)
        baseTester.setUpCreation(defaultCreation())
        baseTester.setUpPlayer(DefaultContentPlayer)

        baseTester.setContent {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
        }

        val bitmap = baseTester.captureRootToImage().asAndroidBitmap()
        assertThat(bitmap.width).isEqualTo(100)
        assertThat(bitmap.height).isEqualTo(60)
        assertThat(bitmap.getPixel(50, 30)).isEqualTo(Color.Cyan.toArgb())
    }

    @Test
    fun setContent_withoutSize_throwsIllegalStateException() {
        val baseTester = RemoteBaseContentTester(composeTestRule)

        val exception =
            assertFailsWith<IllegalStateException> {
                baseTester.setContent {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("setUpSize")
    }

    @Test
    fun setContent_withoutCreation_throwsIllegalStateException() {
        val baseTester = RemoteBaseContentTester(composeTestRule)
        baseTester.setUpSize(SIZE)

        val exception =
            assertFailsWith<IllegalStateException> {
                baseTester.setContent {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("setUpCreation")
    }

    @Test
    fun setContent_withoutPlayer_throwsIllegalStateException() {
        val baseTester = RemoteBaseContentTester(composeTestRule)
        baseTester.setUpSize(SIZE)
        baseTester.setUpCreation(defaultCreation())

        val exception =
            assertFailsWith<IllegalStateException> {
                baseTester.setContent {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("setUpPlayer")
    }

    @Test
    fun setContent_parameterizedAfterSetUpSize_throwsIllegalStateException() {
        val baseTester = RemoteBaseContentTester(composeTestRule)
        baseTester.setUpSize(SIZE)

        val exception =
            assertFailsWith<IllegalStateException> {
                baseTester.setContent(
                    creation = defaultCreation(),
                    player = DefaultContentPlayer,
                    size = SIZE,
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
                }
            }

        assertThat(exception).hasMessageThat().contains("cannot be combined")
    }

    @Test
    fun setContent_withConfiguredCreationWrapper_wrapsCreationOnly() {
        val baseTester = RemoteBaseContentTester(composeTestRule)
        var wrapperSeenByCreation: String? = null
        var wrapperSeenByPlayer: String? = null
        val defaultCreation = defaultCreation()
        baseTester.setUpSize(SIZE)
        baseTester.setUpCreation(
            creation =
                object : RemoteBaseContentTester.Creation {
                    @Composable
                    override fun rememberRemoteDocument(
                        composable: @RemoteComposable @Composable () -> Unit
                    ): MutableState<RecordedDocument?> {
                        wrapperSeenByCreation = LocalWrapperName.current
                        return defaultCreation.rememberRemoteDocument(composable)
                    }
                },
            composableWrapper = { content ->
                CompositionLocalProvider(LocalWrapperName provides "creation") { content() }
            },
        )
        baseTester.setUpPlayer(
            player =
                object : RemoteBaseContentTester.Player {
                    @Composable
                    override fun Play(document: RecordedDocument, size: Size) {
                        wrapperSeenByPlayer = LocalWrapperName.current
                        DefaultContentPlayer.Play(document = document, size = size)
                    }
                }
        )

        baseTester.setContent {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
        }
        baseTester.captureRootToImage()

        assertThat(wrapperSeenByCreation).isEqualTo("creation")
        assertThat(wrapperSeenByPlayer).isEqualTo(NO_WRAPPER)
    }

    @Test
    fun setUpSize_calledDuringSetContent_throwsIllegalStateException() {
        val baseTester = RemoteBaseContentTester(composeTestRule)
        var callbackException: IllegalStateException? = null

        baseTester.setContent(
            creation = defaultCreation(),
            onCoreDocumentCreated = {
                callbackException = assertFailsWith { baseTester.setUpSize(SIZE) }
            },
            player = DefaultContentPlayer,
            size = SIZE,
        ) {
            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
        }
        baseTester.captureRootToImage()

        assertThat(callbackException).hasMessageThat().contains("setUpSize")
    }

    private fun defaultCreation(): DefaultContentCreation =
        DefaultContentCreation(
            remoteCreationDisplayInfo = DISPLAY_INFO,
            profile = RcPlatformProfiles.ANDROIDX,
            writerEvents = RemoteWriterEvents(),
            clock = RemoteClock.SYSTEM,
        )

    companion object {
        private const val NO_WRAPPER = "none"
        private val DISPLAY_INFO =
            RemoteCreationDisplayInfo(width = 100, height = 60, densityDpi = 160)
        private val SIZE = Size(100f, 60f)
        private val LocalWrapperName = compositionLocalOf { NO_WRAPPER }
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
