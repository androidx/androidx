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
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.remotePath
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteTypeface
import androidx.compose.remote.creation.compose.text.RemoteTypeface.Companion.create
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.DownloadableTypefaceResolver
import androidx.compose.remote.player.compose.test.utils.FallbackCreateTypefaceResolver
import androidx.compose.remote.player.compose.test.utils.R
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.compose.remote.player.compose.test.utils.createMockContextWithFont
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(JUnit4::class)
class RemoteCanvasScreenshotTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
        )

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun remoteCanvas_drawText_fontVariations() {
        val width = 300
        val height = 200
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
            val paintNull = RemotePaint {
                typeface = RemoteTypeface.Named("RobotoFlex")
                color = RemoteColor.White
                textSize = 30f.rf
            }
            val paintW100 = RemotePaint {
                typeface = RemoteTypeface.Named("RobotoFlex")
                color = RemoteColor.White
                textSize = 30f.rf
                fontVariationSettings =
                    RemoteFontVariation.Settings(RemoteFontVariation.weight(100.rf))
            }
            val paintW900 = RemotePaint {
                typeface = RemoteTypeface.Named("RobotoFlex")
                color = RemoteColor.White
                textSize = 30f.rf
                fontVariationSettings =
                    RemoteFontVariation.Settings(RemoteFontVariation.weight(900.rf))
            }

            val text = "Hello Font!".rs

            RemoteCanvas(modifier = RemoteModifier.size(width.rdp, height.rdp)) {
                drawText(text, 10f.rf, 40f.rf, paintNull)
                drawText(text, 10f.rf, 90f.rf, paintW100)
                drawText(text, 10f.rf, 140f.rf, paintW900)
            }
        }
    }

    @Test
    fun remoteCanvas_drawText_typefaceStyles() {
        val width = 300
        val height = 250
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
            val paintNormal = RemotePaint {
                typeface = create("sans-serif", RemoteTypeface.Style.Normal)
                color = RemoteColor.White
                textSize = 30f.rf
            }
            val paintBold = RemotePaint {
                typeface = create("sans-serif", RemoteTypeface.Style.Bold)
                color = RemoteColor.White
                textSize = 30f.rf
            }
            val paintItalic = RemotePaint {
                typeface = create("sans-serif", RemoteTypeface.Style.Italic)
                color = RemoteColor.White
                textSize = 30f.rf
            }
            val paintBoldItalic = RemotePaint {
                typeface = create("sans-serif", RemoteTypeface.Style.BoldItalic)
                color = RemoteColor.White
                textSize = 30f.rf
            }

            val text = "Hello Style!".rs

            RemoteCanvas(modifier = RemoteModifier.size(width.rdp, height.rdp)) {
                drawText(text, 10f.rf, 40f.rf, paintNormal)
                drawText(text, 10f.rf, 90f.rf, paintBold)
                drawText(text, 10f.rf, 140f.rf, paintItalic)
                drawText(text, 10f.rf, 190f.rf, paintBoldItalic)
            }
        }
    }

    @Test
    fun remoteCanvas_drawPath_remotePathScope() {
        val width = 200
        val height = 200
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
            RemoteCanvas(modifier = RemoteModifier.size(width.rdp, height.rdp)) {
                val path = remotePath {
                    moveTo(x = 10f.rf, y = 10f.rf)
                    lineTo(x = 190f.rf, y = 10f.rf)
                    lineTo(x = 100f.rf, y = 190f.rf)
                    close()
                }

                val paint = RemotePaint {
                    color = RemoteColor.Red
                    style = RemotePaintingStyle.Fill
                }
                drawPath(path, paint)
            }
        }
    }

    @Test
    fun remoteCanvas_drawText_customRemoteTypeface() {
        val width = 400
        val height = 120
        val mockContext =
            createMockContextWithFont(
                baseContext = context,
                fontInputStream = context.resources.openRawResource(R.font.inconsolata_regular),
            )
        val resolver =
            DownloadableTypefaceResolver(
                context = mockContext,
                next = FallbackCreateTypefaceResolver(),
                isBlocking = true,
            )

        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
            typefaceResolver = resolver,
        ) {
            RemoteCanvas(modifier = RemoteModifier.size(width.rdp, height.rdp)) {
                val paintDefault = RemotePaint {
                    typeface = RemoteTypeface.Default
                    color = RemoteColor.White
                    textSize = 14.rf * density.density
                }
                val paintInconsolata = RemotePaint {
                    typeface = create("google:inconsolata")
                    color = RemoteColor.White
                    textSize = 14f.rf * density.density
                }
                drawText("Hello Default!".rs, 10f.rf, 40f.rf, paintDefault)
                drawText("Hello Inconsolata!".rs, 10f.rf, 90f.rf, paintInconsolata)
            }
        }
    }

    @Test
    fun remoteCanvas_drawPath_addArc() {
        val width = 300
        val height = 300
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
            RemoteCanvas(modifier = RemoteModifier.size(width.rdp, height.rdp)) {
                val path = remotePath {
                    // Arc 1: 0 to 90 degrees
                    addArc(10f.rf, 10f.rf, 90f.rf, 90f.rf, 0f.rf, 90f.rf)
                    // Arc 2: 90 to 270 degrees (sweep 180)
                    addArc(110f.rf, 10f.rf, 190f.rf, 90f.rf, 90f.rf, 180f.rf)
                    // Arc 3: -45 to 45 degrees
                    addArc(210f.rf, 10f.rf, 290f.rf, 90f.rf, -45f.rf, 90f.rf)

                    // Arc 4: Oval vertical
                    addArc(10f.rf, 110f.rf, 70f.rf, 210f.rf, 0f.rf, 270f.rf)
                    // Arc 5: Full circle
                    addArc(110f.rf, 110f.rf, 190f.rf, 190f.rf, 0f.rf, 360f.rf)
                    // Arc 6: Long sweep (e.g. 540 degrees)
                    addArc(210f.rf, 110f.rf, 290f.rf, 190f.rf, 45f.rf, 540f.rf)
                }

                val paint = RemotePaint {
                    color = RemoteColor.Cyan
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 3f.rf
                }
                drawPath(path, paint)
            }
        }
    }

    @Test
    fun remoteCanvas_drawArc_strokeCapsAndUseCenter() {
        val width = 360
        val height = 260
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
            RemoteCanvas(modifier = RemoteModifier.size(width.rdp, height.rdp)) {
                val arcSize = RemoteSize(90f.rf, 90f.rf)

                // Row 1: Stroke caps (Butt, Round, Square) with open arcs (useCenter = false)
                val buttPaint = RemotePaint {
                    color = RemoteColor.Cyan
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 14f.rf
                    strokeCap = RemoteStrokeCap.Butt
                }
                drawArc(
                    paint = buttPaint,
                    startAngle = 150f.rf,
                    sweepAngle = 240f.rf,
                    useCenter = false,
                    topLeft = RemoteOffset(20f.rf, 20f.rf),
                    size = arcSize,
                )

                val roundPaint = RemotePaint {
                    color = RemoteColor.Green
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 14f.rf
                    strokeCap = RemoteStrokeCap.Round
                }
                drawArc(
                    paint = roundPaint,
                    startAngle = 150f.rf,
                    sweepAngle = 240f.rf,
                    useCenter = false,
                    topLeft = RemoteOffset(135f.rf, 20f.rf),
                    size = arcSize,
                )

                val squarePaint = RemotePaint {
                    color = RemoteColor.Yellow
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 14f.rf
                    strokeCap = RemoteStrokeCap.Square
                }
                drawArc(
                    paint = squarePaint,
                    startAngle = 150f.rf,
                    sweepAngle = 240f.rf,
                    useCenter = false,
                    topLeft = RemoteOffset(250f.rf, 20f.rf),
                    size = arcSize,
                )

                // Row 2: Filled pie (useCenter = true), stroked pie (useCenter = true),
                // and segmented progress ring with rounded caps
                val filledPiePaint = RemotePaint {
                    color = RemoteColor.Magenta
                    style = RemotePaintingStyle.Fill
                }
                drawArc(
                    paint = filledPiePaint,
                    startAngle = (-90f).rf,
                    sweepAngle = 135f.rf,
                    useCenter = true,
                    topLeft = RemoteOffset(20f.rf, 140f.rf),
                    size = arcSize,
                )

                val strokedPiePaint = RemotePaint {
                    color = RemoteColor.White
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = 6f.rf
                    strokeCap = RemoteStrokeCap.Butt
                }
                drawArc(
                    paint = strokedPiePaint,
                    startAngle = (-45f).rf,
                    sweepAngle = 210f.rf,
                    useCenter = true,
                    topLeft = RemoteOffset(135f.rf, 140f.rf),
                    size = arcSize,
                )

                // Segmented ring (3 arcs separated by gaps)
                val segColors = listOf(RemoteColor.Red, RemoteColor.Yellow, RemoteColor.Green)
                val segStarts = listOf(135f, 230f, 325f)
                segColors.forEachIndexed { index, segColor ->
                    val segPaint = RemotePaint {
                        color = segColor
                        style = RemotePaintingStyle.Stroke
                        strokeWidth = 10f.rf
                        strokeCap = RemoteStrokeCap.Round
                    }
                    drawArc(
                        paint = segPaint,
                        startAngle = segStarts[index].rf,
                        sweepAngle = 75f.rf,
                        useCenter = false,
                        topLeft = RemoteOffset(250f.rf, 140f.rf),
                        size = arcSize,
                    )
                }
            }
        }
    }
}
