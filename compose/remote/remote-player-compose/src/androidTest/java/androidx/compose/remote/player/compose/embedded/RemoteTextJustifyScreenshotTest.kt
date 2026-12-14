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
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.RemoteEmbeddedScreenshotTestRule
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.matchers.MSSIMMatcher
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.roundToInt
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.model.Statement

/**
 * Instrumented screenshot tests verifying [RemoteTextAlign.Justify] stretches wrapped lines across
 * both the embedded player (`RcPlayer`) and the View player (`RemoteDocumentPlayer`).
 */
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class RemoteTextJustifyScreenshotTest(private val player: PlayerType) {

    enum class PlayerType {
        Embedded,
        View,
    }

    private val context: Context = ApplicationProvider.getApplicationContext()

    class DualPlayerScreenshotRule(
        private val player: PlayerType,
        context: Context,
    ) : TestRule {
        private val embeddedRule =
            if (player == PlayerType.Embedded) {
                RemoteEmbeddedScreenshotTestRule(
                    moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
                    context = context,
                    matcher = MSSIMMatcher(threshold = 0.999),
                )
            } else {
                null
            }

        private val viewRule =
            if (player == PlayerType.View) {
                RemoteScreenshotTestRule(
                    moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
                    context = context,
                    matcher = MSSIMMatcher(threshold = 0.999),
                )
            } else {
                null
            }

        val composeTestRule: ComposeContentTestRule
            get() = embeddedRule?.composeTestRule ?: viewRule!!.composeTestRule

        val rootTestTag: String
            get() =
                if (player == PlayerType.Embedded) {
                    RemoteEmbeddedScreenshotTestRule.ROOT_TEST_TAG
                } else {
                    RemoteScreenshotTestRule.ROOT_TEST_TAG
                }

        override fun apply(base: Statement, description: Description): Statement =
            (embeddedRule ?: viewRule!!).apply(base, description)

        fun setContent(
            remoteCreationDisplayInfo: RemoteCreationDisplayInfo,
            composable: @Composable @RemoteComposable () -> Unit,
        ) {
            if (embeddedRule != null) {
                embeddedRule.setContent(
                    remoteCreationDisplayInfo = remoteCreationDisplayInfo,
                    playComposableWrapper = ComposableWrappers.blackBackground,
                    composable = composable,
                )
            } else {
                viewRule!!.setContent(
                    remoteCreationDisplayInfo = remoteCreationDisplayInfo,
                    playComposableWrapper = ComposableWrappers.blackBackground,
                    composable = composable,
                )
            }
        }

        fun verifyScreenshot() {
            if (embeddedRule != null) {
                embeddedRule.verifyScreenshot()
            } else {
                viewRule!!.verifyScreenshot()
            }
        }
    }

    @get:Rule val playerRule = DualPlayerScreenshotRule(player, context)

    @Test
    fun remoteText_justifyParameter_stretchesWrappedLineToRightEdge() {
        assertJustifiedExtendsBeyondStart {
            RemoteColumn(modifier = RemoteModifier.fillMaxSize()) {
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = SAMPLE_TEXT.rs,
                        modifier = RemoteModifier.fillMaxWidth(),
                        color = Color.White.rc,
                        fontSize = 18.rsp,
                        textAlign = RemoteTextAlign.Start,
                    )
                }
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = SAMPLE_TEXT.rs,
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
    fun remoteText_justifyStyle_stretchesWrappedLineToRightEdge() {
        assertJustifiedExtendsBeyondStart {
            RemoteColumn(modifier = RemoteModifier.fillMaxSize()) {
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = SAMPLE_TEXT.rs,
                        modifier = RemoteModifier.fillMaxWidth(),
                        color = Color.White.rc,
                        fontSize = 18.rsp,
                        style = RemoteTextStyle(textAlign = RemoteTextAlign.Start),
                    )
                }
                RemoteBox(modifier = RemoteModifier.fillMaxWidth().height(100.rdp)) {
                    RemoteText(
                        text = SAMPLE_TEXT.rs,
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
        val density = context.resources.displayMetrics.density
        val widthPx = (200 * density).roundToInt()
        val rowHeightPx = (100 * density).roundToInt()
        val heightPx = rowHeightPx * 2
        val displayInfo =
            RemoteCreationDisplayInfo(
                widthPx,
                heightPx,
                context.resources.displayMetrics.densityDpi,
                context.resources.configuration.fontScale,
            )

        playerRule.setContent(remoteCreationDisplayInfo = displayInfo, composable = composable)
        playerRule.composeTestRule.waitForIdle()
        playerRule.composeTestRule.mainClock.advanceTimeByFrame()
        playerRule.composeTestRule.waitForIdle()

        val bitmap =
            playerRule.composeTestRule
                .onNodeWithTag(playerRule.rootTestTag)
                .captureToImage()
                .asAndroidBitmap()

        val firstLineHeight = rowHeightPx / 3
        val startMaxX = rightmostNonBlackX(bitmap, startY = 0, endY = firstLineHeight)
        val justifyMaxX =
            rightmostNonBlackX(bitmap, startY = rowHeightPx, endY = rowHeightPx + firstLineHeight)

        val minExtraStretchPx = (20 * density).roundToInt()
        val maxRightGapPx = (15 * density).roundToInt()

        assertWithMessage("[$player] Start-aligned text should render pixels on line 1")
            .that(startMaxX)
            .isGreaterThan(0)
        assertWithMessage(
                "[$player] Justified line 1 ($justifyMaxX) should extend further right than Start ($startMaxX)"
            )
            .that(justifyMaxX)
            .isGreaterThan(startMaxX + minExtraStretchPx)
        assertWithMessage("[$player] Justified line 1 should reach near right edge of box")
            .that(justifyMaxX)
            .isAtLeast(bitmap.width - maxRightGapPx)

        playerRule.verifyScreenshot()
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
        private const val SAMPLE_TEXT = "One two three four supercalifragilistic"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = PlayerType.entries.map { arrayOf(it) }
    }
}
