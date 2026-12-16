/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.modifier

import android.content.Context
import androidx.compose.remote.creation.compose.SCREENSHOT_GOLDEN_DIRECTORY
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.painter.RemoteColorPainter
import androidx.compose.remote.creation.compose.shaders.RemoteBrush
import androidx.compose.remote.creation.compose.shaders.horizontalGradient
import androidx.compose.remote.creation.compose.shaders.radialGradient
import androidx.compose.remote.creation.compose.shaders.sweepGradient
import androidx.compose.remote.creation.compose.shaders.verticalGradient
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.rememberNamedRemoteColor
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.state.toRemoteString
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.matchers.MSSIMMatcher
import java.text.DecimalFormat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator-based screenshot test of [BackgroundModifier]. */
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class BackgroundModifierTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
            matcher = MSSIMMatcher(threshold = 0.999),
        )
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val creationDisplayInfo =
        RemoteCreationDisplayInfo(
            width = 200,
            height = 200,
            densityDpi = context.resources.displayMetrics.densityDpi,
            fontScale = context.resources.configuration.fontScale,
        )

    val hexDecimalFormat = DecimalFormat("0")

    fun RemoteInt.toHexDigit(): RemoteString {
        return isEqualTo(15.ri)
            .select(
                "F".rs,
                isEqualTo(14.ri)
                    .select(
                        "E".rs,
                        isEqualTo(13.ri)
                            .select(
                                "D".rs,
                                isEqualTo(12.ri)
                                    .select(
                                        "C".rs,
                                        isEqualTo(11.ri)
                                            .select(
                                                "B".rs,
                                                isEqualTo(10.ri)
                                                    .select(
                                                        "A".rs,
                                                        absoluteValue.toRemoteString(
                                                            hexDecimalFormat
                                                        ),
                                                    ),
                                            ),
                                    ),
                            ),
                    ),
            )
    }

    fun RemoteFloat.toHexString(): RemoteString {
        return (toRemoteInt() / 16.ri).toHexDigit() + (toRemoteInt() % 16.ri).toHexDigit()
    }

    fun RemoteColor.toHexString(): RemoteString {
        return "0x".rs +
            (alpha * 255f.rf).toHexString() +
            (red * 255f.rf).toHexString() +
            (green * 255f.rf).toHexString() +
            (blue * 255f.rf).toHexString()
    }

    @Test
    fun backgroundRemoteColor() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val blue = RemoteColor.Blue
            DemoBox("background(".rs + blue.toHexString() + ".rc)".rs) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(blue))
            }
        }
    }

    @Test
    fun backgroundSolidColorNamedRemote() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val blue = rememberNamedRemoteColor("ABC", RemoteColor.Blue)
            DemoBox("background(".rs + blue.toHexString() + ".rc named)".rs) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(blue))
            }
        }
    }

    @Test
    fun backgroundSolidColor() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val blue = RemoteColor.Blue
            DemoBox("background(0x".rs + Integer.toHexString(blue.constantValue).rs + ")".rs) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(blue))
            }
        }
    }

    @Test
    fun backgroundVerticalGradient() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            DemoBox("verticalGradient(listOf(Color.Blue, Color.Red))".rs) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .background(
                                RemoteBrush.verticalGradient(
                                    listOf(RemoteColor.Blue, RemoteColor.Red)
                                )
                            )
                )
            }
        }
    }

    @Test
    fun backgroundHorizontalGradient() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            DemoBox("horizontalGradient(listOf(Color.Blue, Color.Red))".rs) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .background(
                                RemoteBrush.horizontalGradient(
                                    listOf(RemoteColor.Blue, RemoteColor.Red)
                                )
                            )
                )
            }
        }
    }

    @Test
    fun backgroundRadialGradient() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            DemoBox("radialGradient(listOf(Color.Blue, Color.Red))".rs) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .background(
                                RemoteBrush.radialGradient(
                                    listOf(RemoteColor.Blue, RemoteColor.Red)
                                )
                            )
                )
            }
        }
    }

    @Test
    fun backgroundSweepGradient() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            DemoBox("sweepGradient(listOf(Color.Blue, Color.Red))".rs) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .background(
                                RemoteBrush.sweepGradient(listOf(RemoteColor.Blue, RemoteColor.Red))
                            )
                )
            }
        }
    }

    @Test
    fun backgroundRemotePainter() {
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo = creationDisplayInfo,
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val blue = RemoteColor.Blue
            DemoBox("background(painterRemoteColor(Color.Blue))".rs) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize().background(painter = RemoteColorPainter(blue))
                )
            }
        }
    }

    @RemoteComposable
    @Composable
    private fun DemoBox(title: RemoteString, content: @RemoteComposable @Composable () -> Unit) {
        RemoteBox(
            modifier = RemoteModifier.fillMaxSize(),
            contentAlignment = RemoteAlignment.Center,
        ) {
            content()
            RemoteBox(
                modifier = RemoteModifier.fillMaxSize(),
                contentAlignment = RemoteAlignment.BottomCenter,
            ) {
                RemoteText(title, color = RemoteColor.White, fontSize = 8.rsp)
            }
        }
    }
}
