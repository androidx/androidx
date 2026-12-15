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

package androidx.compose.remote.player.compose.embedded

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pixel verification that [RemoteTextAlign.Justify] stretches wrapped lines in both players. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteTextJustifyPixelTest(private val player: PlayerUnderTest) {

    @get:Rule val rule = RemotePlayerTestRule(player)

    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun remoteText_justify_stretchesFirstLineToRightEdge() {
        assertJustifiedExtendsBeyondStart {
            RemoteColumn(modifier = RemoteModifier.fillMaxSize().background(Color.Black.rc)) {
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = "One two three four supercalifragilistic".rs,
                        modifier = RemoteModifier.fillMaxWidth(),
                        color = Color.White.rc,
                        fontSize = 18.rsp,
                        textAlign = RemoteTextAlign.Start,
                    )
                }
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = "One two three four supercalifragilistic".rs,
                        modifier = RemoteModifier.fillMaxWidth(),
                        color = Color.White.rc,
                        fontSize = 18.rsp,
                        textAlign = RemoteTextAlign.Justify,
                    )
                }
            }
        }
    }

    @Test
    fun remoteText_justifyStyle_stretchesFirstLineToRightEdge() {
        assertJustifiedExtendsBeyondStart {
            RemoteColumn(modifier = RemoteModifier.fillMaxSize().background(Color.Black.rc)) {
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = "One two three four supercalifragilistic".rs,
                        modifier = RemoteModifier.fillMaxWidth(),
                        color = Color.White.rc,
                        fontSize = 18.rsp,
                        style = RemoteTextStyle(textAlign = RemoteTextAlign.Start),
                    )
                }
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = "One two three four supercalifragilistic".rs,
                        modifier = RemoteModifier.fillMaxWidth(),
                        color = Color.White.rc,
                        fontSize = 18.rsp,
                        style = RemoteTextStyle(textAlign = RemoteTextAlign.Justify),
                    )
                }
            }
        }
    }

    private fun assertJustifiedExtendsBeyondStart(
        composable: @Composable @RemoteComposable () -> Unit
    ) {
        val doc = runBlocking {
            captureRule.captureDocument(context = context, content = composable)
        }

        rule.play(doc, width = 200, height = 200)
        val bitmap = rule.composeRule.onRoot().captureToImage().asAndroidBitmap()

        val startFirstLineMaxX = rightmostNonBlackX(bitmap, startY = 0, endY = 35)
        val justifyFirstLineMaxX = rightmostNonBlackX(bitmap, startY = 100, endY = 135)

        assertWithMessage("[$player] Start-aligned text should render pixels on line 1")
            .that(startFirstLineMaxX)
            .isGreaterThan(0)
        assertWithMessage(
                "[$player] Justified line 1 ($justifyFirstLineMaxX) should extend further right than Start ($startFirstLineMaxX)"
            )
            .that(justifyFirstLineMaxX)
            .isGreaterThan(startFirstLineMaxX + 20)
        assertWithMessage("[$player] Justified line 1 should reach near right edge of 200px box")
            .that(justifyFirstLineMaxX)
            .isAtLeast(bitmap.width - 15)
    }

    private fun rightmostNonBlackX(bitmap: Bitmap, startY: Int, endY: Int): Int {
        var maxX = -1
        for (y in startY until minOf(endY, bitmap.height)) {
            for (x in bitmap.width - 1 downTo 0) {
                val px = bitmap.getPixel(x, y)
                if (
                    AndroidColor.red(px) > 16 ||
                        AndroidColor.green(px) > 16 ||
                        AndroidColor.blue(px) > 16
                ) {
                    if (x > maxX) maxX = x
                    break
                }
            }
        }
        return maxX
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = PlayerUnderTest.parameters()
    }
}
