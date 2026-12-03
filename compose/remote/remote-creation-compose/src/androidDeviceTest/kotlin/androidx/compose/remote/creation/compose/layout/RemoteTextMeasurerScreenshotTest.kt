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

package androidx.compose.remote.creation.compose.layout

import android.content.Context
import androidx.compose.remote.creation.compose.SCREENSHOT_GOLDEN_DIRECTORY
import androidx.compose.remote.creation.compose.capture.LocalRemoteDensity
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.clamp
import androidx.compose.remote.creation.compose.state.max
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.matchers.MSSIMMatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Screenshot tests exercising app-style sizing and positioning driven by [RemoteTextMeasurer]
 * results:
 * - Scaling font size from measured width (hand-rolled autosize text)
 * - Sizing pill containers and underlines from measured text width
 * - Centering canvas-drawn text horizontally using measured width
 */
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class RemoteTextMeasurerScreenshotTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
            matcher = MSSIMMatcher(threshold = 0.999),
        )

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun autosizeText_scalesFontSizeFromMeasuredWidth() {
        val width = 440
        val height = 340

        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val density = LocalRemoteDensity.current
            val baseFontSp = 28f
            val baseStyle = RemoteTextStyle(fontSize = baseFontSp.rsp)
            val measurer = rememberRemoteTextMeasurer(style = baseStyle)
            val baseFontPx = baseFontSp.rf * density.density * density.fontScale
            val minFontPx = 10f.rf * density.density * density.fontScale
            val values = listOf("72", "12,345", "+1234567")

            RemoteCanvas(modifier = RemoteModifier.fillMaxSize()) {
                val boxLeft = 40f.rf
                val boxWidth = 360f.rf
                val availableWidth = 310f.rf
                val boxHeight = 86f.rf
                val boxPaint = RemotePaint {
                    color = Color.Gray.rc
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 2f.rf
                }

                values.forEachIndexed { index, value ->
                    val text = value.rs
                    val top = (20f + index * 104f).rf
                    drawRect(
                        paint = boxPaint,
                        topLeft = RemoteOffset(boxLeft, top),
                        size = RemoteSize(boxWidth, boxHeight),
                    )
                    val measured = measurer.measureSingleLine(text)
                    val measuredWidth = max(1f.rf, measured.size.width)
                    val scale = clamp(availableWidth / measuredWidth, minFontPx / baseFontPx, 1f.rf)
                    val scaledFontPx = baseFontPx * scale
                    val textPaint = RemotePaint {
                        color = RemoteColor.White
                        textSize = scaledFontPx
                    }
                    val scaledWidth = measured.size.width * scale
                    val textX = boxLeft + (boxWidth - scaledWidth) / 2f.rf
                    val textY = top + (boxHeight + scaledFontPx * 0.72f.rf) / 2f.rf
                    drawText(text, textX, textY, textPaint)
                }
            }
        }
    }

    @Test
    fun containerSizedFromMeasuredText() {
        val width = 480
        val height = 320

        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val density = LocalRemoteDensity.current
            val textStyle = RemoteTextStyle(fontSize = 16.rsp)
            val measurer = rememberRemoteTextMeasurer(style = textStyle)
            val textPx = 16f.rf * density.density * density.fontScale
            val labels = listOf("72 BPM", "148 BPM", "12,345 steps")

            RemoteCanvas(modifier = RemoteModifier.fillMaxSize()) {
                val pillPaint = RemotePaint {
                    color = Color(0xFF1B5E20).rc
                    style = RemotePaintingStyle.Fill
                }
                val underlinePaint = RemotePaint {
                    color = Color.Cyan.rc
                    style = RemotePaintingStyle.Fill
                }
                val textPaint = RemotePaint {
                    color = RemoteColor.White
                    textSize = textPx
                }

                val left = 24f.rf
                val padX = 24f.rf
                val padY = 12f.rf

                labels.forEachIndexed { index, label ->
                    val text = label.rs
                    val bounds = measurer.measureSingleLine(text)
                    val top = (20f + index * 96f).rf
                    val pillWidth = bounds.size.width + padX * 2f.rf
                    val pillHeight = bounds.size.height + padY * 2f.rf
                    val radius = pillHeight / 2f.rf

                    drawRoundRect(
                        paint = pillPaint,
                        topLeft = RemoteOffset(left, top),
                        size = RemoteSize(pillWidth, pillHeight),
                        cornerRadius = RemoteCornerRadius(radius, radius),
                    )
                    drawText(text, left + padX, top + padY + bounds.baseline, textPaint)
                    drawRect(
                        paint = underlinePaint,
                        topLeft = RemoteOffset(left + padX, top + pillHeight + 6f.rf),
                        size = RemoteSize(bounds.size.width, 6f.rf),
                    )
                }
            }
        }
    }

    @Test
    fun centeredCanvasText_positionedFromMeasuredWidth() {
        val width = 560
        val height = 240

        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val density = LocalRemoteDensity.current
            val titleStyle = RemoteTextStyle(fontSize = 16.rsp)
            val measurer = rememberRemoteTextMeasurer(style = titleStyle)
            val shortTitle = "Play".rs
            val longTitle = "Now Playing Track".rs
            val shortBounds = measurer.measureSingleLine(shortTitle)
            val longBounds = measurer.measureSingleLine(longTitle)
            val textPx = 16f.rf * density.density * density.fontScale

            RemoteCanvas(modifier = RemoteModifier.fillMaxSize()) {
                val centerX = this.width / 2f.rf
                val guidePaint = RemotePaint {
                    color = Color.DarkGray.rc
                    strokeWidth = 2f.rf
                }
                val boxPaint = RemotePaint {
                    color = Color.Cyan.rc
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 2f.rf
                }
                val textPaint = RemotePaint {
                    color = RemoteColor.White
                    textSize = textPx
                }

                // Vertical center guide line
                drawLine(
                    paint = guidePaint,
                    start = RemoteOffset(centerX, 0f.rf),
                    end = RemoteOffset(centerX, this.height),
                )

                // Short title centered from measured width
                val shortX = centerX - shortBounds.size.width / 2f.rf
                val shortTop = 36f.rf
                drawRect(
                    paint = boxPaint,
                    topLeft = RemoteOffset(shortX, shortTop),
                    size = shortBounds.size,
                )
                drawText(shortTitle, shortX, shortTop + shortBounds.baseline, textPaint)

                // Long title centered from measured width
                val longX = centerX - longBounds.size.width / 2f.rf
                val longTop = 132f.rf
                drawRect(
                    paint = boxPaint,
                    topLeft = RemoteOffset(longX, longTop),
                    size = longBounds.size,
                )
                drawText(longTitle, longX, longTop + longBounds.baseline, textPaint)
            }
        }
    }
}
