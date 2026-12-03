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
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.compose.runtime.Composable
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
 * Screenshot tests exercising round watch screen dimensions (small 192dp and large 227dp) and font
 * scales (1.0x and 1.24x) with a composite watch layout (round clip, progress arc, scaled text,
 * weighted row, and pill badge).
 */
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class RemoteWatchDisplayConfigScreenshotTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
            matcher = MSSIMMatcher(threshold = 0.999),
        )

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun roundWatch_small192dp_fontScale1_0() {
        runWatchTest(sizeDp = SMALL_WATCH_DP, fontScale = 1.0f)
    }

    @Test
    fun roundWatch_large227dp_fontScale1_0() {
        runWatchTest(sizeDp = LARGE_WATCH_DP, fontScale = 1.0f)
    }

    @Test
    fun roundWatch_small192dp_fontScale1_24() {
        runWatchTest(sizeDp = SMALL_WATCH_DP, fontScale = 1.24f)
    }

    @Test
    fun roundWatch_large227dp_fontScale1_24() {
        runWatchTest(sizeDp = LARGE_WATCH_DP, fontScale = 1.24f)
    }

    private fun runWatchTest(sizeDp: Int, fontScale: Float) {
        val density = context.resources.displayMetrics.density
        val densityDpi = context.resources.displayMetrics.densityDpi
        val sizePx = (sizeDp * density).toInt()
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width = sizePx,
                    height = sizePx,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            WatchMetricScreen()
        }
    }

    @RemoteComposable
    @Composable
    private fun WatchMetricScreen() {
        RemoteBox(
            modifier =
                RemoteModifier.fillMaxSize()
                    .clip(RemoteCircleShape)
                    .background(Color(0xFF101418).rc),
            contentAlignment = RemoteAlignment.Center,
        ) {
            // Outer circular progress arc
            RemoteCanvas(modifier = RemoteModifier.fillMaxSize()) {
                val inset = 8.rdp.toPx()
                val arcSize = RemoteSize(width - inset * 2f.rf, height - inset * 2f.rf)
                val trackPaint = RemotePaint {
                    color = Color(0xFF2C353D).rc
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 6.rdp.toPx()
                    strokeCap = RemoteStrokeCap.Round
                }
                val progressPaint = RemotePaint {
                    color = Color(0xFF4CAF50).rc
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 6.rdp.toPx()
                    strokeCap = RemoteStrokeCap.Round
                }
                drawArc(
                    paint = trackPaint,
                    startAngle = 135f.rf,
                    sweepAngle = 270f.rf,
                    useCenter = false,
                    topLeft = RemoteOffset(inset, inset),
                    size = arcSize,
                )
                drawArc(
                    paint = progressPaint,
                    startAngle = 135f.rf,
                    sweepAngle = 195f.rf,
                    useCenter = false,
                    topLeft = RemoteOffset(inset, inset),
                    size = arcSize,
                )
            }

            // Inner metric column
            RemoteColumn(
                modifier =
                    RemoteModifier.fillMaxSize().padding(horizontal = 24.rdp, vertical = 22.rdp),
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
                verticalArrangement = RemoteArrangement.Center,
            ) {
                RemoteText(
                    text = "ACTIVE RUN".rs,
                    color = Color(0xFF81C784).rc,
                    fontSize = 11.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
                RemoteText(
                    text = "148".rs,
                    color = RemoteColor.White,
                    fontSize = 36.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                    maxLines = 1,
                )
                RemoteRow(
                    modifier = RemoteModifier.fillMaxWidth().padding(top = 6.rdp),
                    horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
                ) {
                    MetricPill(
                        label = "5.2 km",
                        modifier = RemoteModifier.weight(1f.rf),
                    )
                    MetricPill(
                        label = "28:14",
                        modifier = RemoteModifier.weight(1f.rf),
                    )
                }
            }
        }
    }

    @RemoteComposable
    @Composable
    private fun MetricPill(label: String, modifier: RemoteModifier = RemoteModifier) {
        RemoteBox(
            modifier =
                modifier
                    .clip(RemoteRoundedCornerShape(percent = 50))
                    .background(Color(0xFF263238).rc)
                    .padding(horizontal = 6.rdp, vertical = 4.rdp),
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteText(
                text = label.rs,
                color = RemoteColor.White,
                fontSize = 12.rsp,
                textAlign = RemoteTextAlign.Center,
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
        }
    }

    private companion object {
        const val SMALL_WATCH_DP = 192
        const val LARGE_WATCH_DP = 227
    }
}
