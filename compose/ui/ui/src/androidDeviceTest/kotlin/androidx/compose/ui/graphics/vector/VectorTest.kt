/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.compose.ui.graphics.vector

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixels
import androidx.compose.ui.Alignment
import androidx.compose.ui.AtLeastSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.GraphicsResourceCache
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsResourceCache
import androidx.compose.ui.platform.LocalImageVectorCache
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.ImageVectorCache
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.tests.R
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertSame
import org.junit.Assert
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class VectorTest {

    @get:Rule val rule = createAndroidComposeRule<RotationActivity>()

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorTint() {
        rule.setContent { VectorTint() }

        takeScreenShot(200).apply { assertEquals(getPixel(100, 100), Color.Cyan.toArgb()) }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorIntrinsicTint() {
        rule.setContent {
            val background =
                Modifier.paint(
                    createTestVectorPainter(200, Color.Magenta),
                    alignment = Alignment.Center,
                )
            AtLeastSize(size = 200, modifier = background) {}
        }
        takeScreenShot(200).apply { assertEquals(getPixel(100, 100), Color.Magenta.toArgb()) }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorIntrinsicTintFirstFrame() {
        var vector: VectorPainter? = null
        rule.setContent {
            vector = createTestVectorPainter(200, Color.Magenta)

            val bitmap = remember {
                val bitmap = ImageBitmap(200, 200)
                val canvas = Canvas(bitmap)
                val bitmapSize = Size(200f, 200f)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, bitmapSize) {
                    with(vector!!) { draw(bitmapSize) }
                }
                bitmap
            }

            val background = Modifier.paint(BitmapPainter(bitmap))

            AtLeastSize(size = 200, modifier = background) {}
        }
        takeScreenShot(200).apply { assertEquals(getPixel(100, 100), Color.Magenta.toArgb()) }
        assertEquals(ImageBitmapConfig.Alpha8, vector!!.bitmapConfig)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorAlignment() {
        rule.setContent { VectorTint(minimumSize = 450, alignment = Alignment.BottomEnd) }

        takeScreenShot(450).apply { assertEquals(getPixel(430, 430), Color.Cyan.toArgb()) }
    }

    @Test
    fun testVectorSkipsRecompositionOnNoChange() {
        val state = mutableIntStateOf(0)
        var composeCount = 0
        var vectorComposeCount = 0

        val composeVector: @Composable @VectorComposable (Float, Float) -> Unit =
            { viewportWidth, viewportHeight ->
                vectorComposeCount++
                Path(
                    fill = SolidColor(Color.Blue),
                    pathData =
                        PathData {
                            lineTo(viewportWidth, 0f)
                            lineTo(viewportWidth, viewportHeight)
                            lineTo(0f, viewportHeight)
                            close()
                        },
                )
            }

        rule.setContent {
            composeCount++
            // Arbitrary read to force composition here and verify the subcomposition below skips
            state.intValue
            val vectorPainter =
                rememberVectorPainter(
                    defaultWidth = 10.dp,
                    defaultHeight = 10.dp,
                    autoMirror = false,
                    content = composeVector,
                )
            Image(vectorPainter, null, modifier = Modifier.size(20.dp))
        }

        state.intValue = 1
        rule.waitForIdle()
        assertEquals(2, composeCount) // Arbitrary state read should compose twice
        assertEquals(1, vectorComposeCount) // Vector is identical so should compose once
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorInvalidation() {
        val testCase = VectorInvalidationTestCase()
        rule.setContent { testCase.TestVector() }

        rule.waitUntil { testCase.measured }
        val size = testCase.vectorSize
        takeScreenShot(size).apply {
            assertEquals(Color.Blue.toArgb(), getPixel(5, size - 5))
            assertEquals(Color.White.toArgb(), getPixel(size - 5, 5))
        }

        testCase.measured = false
        rule.runOnUiThread { testCase.toggle() }

        rule.waitUntil { testCase.measured }

        takeScreenShot(size).apply {
            assertEquals(Color.White.toArgb(), getPixel(5, size - 5))
            assertEquals(Color.Red.toArgb(), getPixel(size - 5, 5))
        }
    }

    @Test
    fun testVectorDisposal() {
        val composeVector = mutableStateOf(true)
        var initCount = 0
        var disposeCount = 0
        val disposeLatch = CountDownLatch(1)
        rule.setContent {
            if (composeVector.value) {
                rememberVectorPainter(
                    defaultWidth = 16.dp,
                    defaultHeight = 16.dp,
                    viewportWidth = 16f,
                    viewportHeight = 16f,
                    autoMirror = false,
                ) { _, _ ->
                    DisposableEffect(Unit) {
                        initCount++
                        onDispose {
                            disposeCount++
                            disposeLatch.countDown()
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        composeVector.value = false

        rule.waitForIdle()

        assertTrue(disposeLatch.await(3000, TimeUnit.MILLISECONDS))
        assertEquals(initCount, disposeCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorRendersOnceOnFirstFrame() {
        var drawCount = 0
        val testTag = "TestTag"
        rule.setContent {
            Box(
                modifier =
                    Modifier.wrapContentSize()
                        .drawBehind { drawCount++ }
                        .paint(painterResource(R.drawable.ic_triangle2))
                        .testTag(testTag)
            )
        }

        rule.onNodeWithTag(testTag).captureToImage().toPixelMap().apply {
            assertEquals(1, drawCount)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorDrawsOnEveryInvalidation() {
        var drawCount = 0
        val testTag = "TestTag"
        var vectorPainter: VectorPainter? = null
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = 10.dp,
                    defaultHeight = 10.dp,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Group {
                        Path(
                            fill = SolidColor(Color.Blue),
                            pathData =
                                PathData {
                                    lineTo(viewportWidth, 0f)
                                    lineTo(viewportWidth, viewportHeight)
                                    lineTo(0f, viewportHeight)
                                    close()
                                },
                        )
                    }
                }
            Box(
                modifier =
                    Modifier.wrapContentSize()
                        .drawBehind { drawCount++ }
                        .paint(vectorPainter)
                        .testTag(testTag)
            )
        }

        vectorPainter?.vector?.invalidateCallback?.invoke()
        rule.waitForIdle()
        assertEquals(2, drawCount)

        vectorPainter?.vector?.invalidateCallback?.invoke()
        rule.waitForIdle()
        assertEquals(3, drawCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorClipPath() {
        rule.setContent { VectorClip() }

        takeScreenShot(200).apply {
            assertEquals(getPixel(100, 50), Color.Cyan.toArgb())
            assertEquals(getPixel(100, 150), Color.Black.toArgb())
        }
    }

    @Test
    fun testVectorZeroSizeDoesNotCrash() {
        // Make sure that if we are given the size of zero we should not crash and instead
        // act as a no-op
        rule.setContent { Box(modifier = Modifier.size(0.dp).paint(createTestVectorPainter())) }
    }

    @Test
    fun testVectorZeroWidthDoesNotCrash() {
        rule.setContent {
            Box(modifier = Modifier.width(0.dp).height(100.dp).paint(createTestVectorPainter()))
        }
    }

    @Test
    fun testVectorZeroHeightDoesNotCrash() {
        rule.setContent {
            Box(modifier = Modifier.width(50.dp).height(0.dp).paint(createTestVectorPainter()))
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorTrimPath() {
        rule.setContent { VectorTrim() }

        takeScreenShot(200).apply {
            fun colorToHexString(color: Int): String = String.format("#%08X", color)

            assertEquals("#FFFFFF00", colorToHexString(getPixel(25, 100)))
            assertEquals("#FF0000FF", colorToHexString(getPixel(100, 100)))
            assertEquals("#FFFFFF00", colorToHexString(getPixel(175, 100)))
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testImageVectorChangeOnStateChange() {
        val defaultWidth = 48.dp
        val defaultHeight = 48.dp
        val viewportWidth = 24f
        val viewportHeight = 24f

        val icon1 =
            ImageVector.Builder(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                )
                .addPath(
                    fill = SolidColor(Color.Black),
                    pathData =
                        PathData {
                            lineTo(viewportWidth, 0f)
                            lineTo(viewportWidth, viewportHeight)
                            lineTo(0f, 0f)
                            close()
                        },
                )
                .build()

        val icon2 =
            ImageVector.Builder(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                )
                .addPath(
                    fill = SolidColor(Color.Black),
                    pathData =
                        PathData {
                            lineTo(0f, viewportHeight)
                            lineTo(viewportWidth, viewportHeight)
                            lineTo(0f, 0f)
                            close()
                        },
                )
                .build()

        val testTag = "iconClick"
        rule.setContent {
            val clickState = remember { mutableStateOf(false) }
            Image(
                imageVector = if (clickState.value) icon1 else icon2,
                contentDescription = null,
                modifier =
                    Modifier.testTag(testTag)
                        .size(icon1.defaultWidth, icon1.defaultHeight)
                        .background(Color.Red)
                        .clickable { clickState.value = !clickState.value },
                alignment = Alignment.TopStart,
                contentScale = ContentScale.FillHeight,
            )
        }

        rule.onNodeWithTag(testTag).apply {
            captureToImage().asAndroidBitmap().apply {
                assertEquals(Color.Red.toArgb(), getPixel(width - 2, 0))
                assertEquals(Color.Red.toArgb(), getPixel(2, 0))
                assertEquals(Color.Red.toArgb(), getPixel(width - 1, height - 4))

                assertEquals(Color.Black.toArgb(), getPixel(0, 2))
                assertEquals(Color.Black.toArgb(), getPixel(0, height - 2))
                assertEquals(Color.Black.toArgb(), getPixel(width - 4, height - 2))
            }
            performClick()
        }

        rule.waitForIdle()

        rule.onNodeWithTag(testTag).captureToImage().asAndroidBitmap().apply {
            assertEquals(Color.Black.toArgb(), getPixel(width - 2, 0))
            assertEquals(Color.Black.toArgb(), getPixel(2, 0))
            assertEquals(Color.Black.toArgb(), getPixel(width - 1, height - 4))

            assertEquals(Color.Red.toArgb(), getPixel(0, 2))
            assertEquals(Color.Red.toArgb(), getPixel(0, height - 2))
            assertEquals(Color.Red.toArgb(), getPixel(width - 4, height - 2))
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testDrawWithoutColorFilterAfterPreviouslyConfigured() {
        val defaultWidth = 24.dp
        val defaultHeight = 24.dp
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null

        var tint: ColorFilter? by mutableStateOf(ColorFilter.tint(Color.Green))
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Path(
                        fill = SolidColor(Color.Blue),
                        pathData =
                            PathData {
                                lineTo(viewportWidth, 0f)
                                lineTo(viewportWidth, viewportHeight)
                                lineTo(0f, viewportHeight)
                                close()
                            },
                    )
                }
            Image(
                painter = vectorPainter!!,
                contentDescription = null,
                modifier = Modifier.testTag(testTag).background(Color.Red),
                contentScale = ContentScale.FillBounds,
                colorFilter = tint,
            )
        }

        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Green }

        tint = null
        rule.waitForIdle()
        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }
        assertEquals(ImageBitmapConfig.Alpha8, vectorPainter!!.bitmapConfig)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testDrawWithColorFilterAfterNotPreviouslyConfigured() {
        val defaultWidth = 24.dp
        val defaultHeight = 24.dp
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null

        var tint: ColorFilter? by mutableStateOf(null)
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Path(
                        fill = SolidColor(Color.Blue),
                        pathData =
                            PathData {
                                lineTo(viewportWidth, 0f)
                                lineTo(viewportWidth, viewportHeight)
                                lineTo(0f, viewportHeight)
                                close()
                            },
                    )
                }
            Image(
                painter = vectorPainter!!,
                contentDescription = null,
                modifier = Modifier.testTag(testTag).background(Color.Red),
                contentScale = ContentScale.FillBounds,
                colorFilter = tint,
            )
        }

        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }

        tint = ColorFilter.tint(Color.Green)
        rule.waitForIdle()
        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Green }
        assertEquals(ImageBitmapConfig.Alpha8, vectorPainter!!.bitmapConfig)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testDrawWhenVectorHasOneColorWithAlpha() {
        val backgroundColor = Color.Red
        val brushColor = Color.Blue.copy(alpha = 0.5F)
        val compositeColor = brushColor.compositeOver(backgroundColor)
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = 24.dp,
                    defaultHeight = 24.dp,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Path(
                        fill = SolidColor(brushColor),
                        pathData =
                            PathData {
                                lineTo(viewportWidth, 0f)
                                lineTo(viewportWidth, viewportHeight)
                                lineTo(0f, viewportHeight)
                                close()
                            },
                    )
                }
            Image(
                painter = vectorPainter,
                contentDescription = null,
                modifier = Modifier.testTag(testTag).background(backgroundColor),
            )
        }

        val isBitmapConfigAlpha8 = vectorPainter?.bitmapConfig == ImageBitmapConfig.Alpha8
        assertTrue("Bitmap config was not Alpha8", isBitmapConfigAlpha8)

        rule.onNodeWithTag(testTag).captureToImage().assertPixels { compositeColor }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicClearBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Clear)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSrcBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Src)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDstBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Dst)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSrcOverBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.SrcOver, expectedConfig = ImageBitmapConfig.Alpha8)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDstOverBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.DstOver)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSrcInBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.SrcIn, expectedConfig = ImageBitmapConfig.Alpha8)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDstInBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.DstIn)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSrcOutBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.SrcOut)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDstOutBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.DstOut)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSrcAtopBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.SrcAtop)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDstAtopBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.DstAtop)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicXorBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Xor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicPlusBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Plus)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicModulateBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Modulate)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicScreenBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Screen)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicOverlayBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Overlay)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDarkenBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Darken)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicLightenBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Lighten)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicColorDodgeBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.ColorDodge)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicColorBurnBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.ColorBurn)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicHardlightBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Hardlight)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSoftLightBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Softlight)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicDifferenceBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Difference)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicExclusionBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Exclusion)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicMultiplyBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Multiply)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicHueBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Hue)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicSaturationBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Saturation)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicColorBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Color)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithIntrinsicLuminosityBlendMode() {
        verifyAlphaMaskWithBlendModes(BlendMode.Luminosity)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawClearBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Clear))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSrcBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Src))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDstBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Dst))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSrcOverBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.SrcOver),
            expectedConfig = ImageBitmapConfig.Alpha8,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDstOverBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.DstOver)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSrcInBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.SrcIn),
            expectedConfig = ImageBitmapConfig.Alpha8,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDstInBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.DstIn))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSrcOutBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.SrcOut)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDstOutBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.DstOut)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSrcAtopBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.SrcAtop)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDstAtopBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.DstAtop)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawXorBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Xor))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawPlusBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Plus))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawModulateBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Modulate)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawScreenBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Screen)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawOverlayBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Overlay)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDarkenBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Darken)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawLightenBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Lighten)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawColorDodgeBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.ColorDodge)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawColorBurnBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.ColorBurn)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawHardlightBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Hardlight)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSoftLightBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Softlight)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawDifferenceBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Difference)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawExclusionBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Exclusion)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawMultiplyBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Multiply)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawHueBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Hue))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawSaturationBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Saturation)
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawColorBlendMode() {
        verifyAlphaMaskWithBlendModes(colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Color))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testAlphaMaskWithDrawLuminosityBlendMode() {
        verifyAlphaMaskWithBlendModes(
            colorFilter = ColorFilter.tint(Color.Yellow, BlendMode.Luminosity)
        )
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun verifyAlphaMaskWithBlendModes(
        intrinsicBlendMode: BlendMode = BlendMode.SrcIn,
        colorFilter: ColorFilter? = null,
        expectedConfig: ImageBitmapConfig? = null,
    ) {
        val defaultWidth = 24.dp
        val defaultHeight = 24.dp
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null

        // Create a gradient of the same color as a solid in order to verify behavior
        // of intrinsic color filter usage both with and without the optimization to tint
        // use a tinted alpha channel bitmap instead of a ARGB8888
        val solidBlueGradient = Brush.horizontalGradient(listOf(Color.Blue, Color.Blue))
        val solidBlueColor = SolidColor(Color.Blue)
        var targetBrush: Brush by mutableStateOf(solidBlueColor)
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    tintColor = Color.Cyan,
                    tintBlendMode = intrinsicBlendMode,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Path(
                        fill = targetBrush,
                        pathData =
                            PathData {
                                lineTo(viewportWidth, 0f)
                                lineTo(viewportWidth, viewportHeight)
                                lineTo(0f, viewportHeight)
                                close()
                            },
                    )
                }
            Image(
                painter = vectorPainter!!,
                contentDescription = null,
                modifier =
                    Modifier.testTag(testTag)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Yellow, Color.Transparent)
                            )
                        )
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
                contentScale = ContentScale.FillBounds,
                colorFilter = colorFilter,
            )
        }

        rule.waitForIdle()

        val solidBrushImage = rule.onNodeWithTag(testTag).captureToImage()
        if (expectedConfig != null) {
            assertEquals(expectedConfig, vectorPainter!!.bitmapConfig)
        }

        targetBrush = solidBlueGradient
        rule.waitForIdle()

        val gradientBrushImage = rule.onNodeWithTag(testTag).captureToImage()

        assertArrayEquals(
            "Optimized vector does not match expected for $intrinsicBlendMode",
            gradientBrushImage.toPixelMap().buffer,
            solidBrushImage.toPixelMap().buffer,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testPathColorChangeUpdatesBitmapConfig() {
        val defaultWidth = 24.dp
        val defaultHeight = 24.dp
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null
        var brush: Brush by mutableStateOf(SolidColor(Color.Blue))
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Path(
                        fill = brush,
                        pathData =
                            PathData {
                                lineTo(viewportWidth, 0f)
                                lineTo(viewportWidth, viewportHeight)
                                lineTo(0f, viewportHeight)
                                close()
                            },
                    )
                }
            Image(
                painter = vectorPainter!!,
                contentDescription = null,
                modifier =
                    Modifier.testTag(testTag)
                        .size(defaultWidth * 8, defaultHeight * 2)
                        .background(Color.Red),
                contentScale = ContentScale.FillBounds,
            )
        }

        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }
        assertEquals(ImageBitmapConfig.Alpha8, vectorPainter!!.bitmapConfig)

        brush = Brush.horizontalGradient(listOf(Color.Blue, Color.Blue))
        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }
        assertEquals(ImageBitmapConfig.Argb8888, vectorPainter!!.bitmapConfig)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testGroupPathColorChangeUpdatesBitmapConfig() {
        val defaultWidth = 24.dp
        val defaultHeight = 24.dp
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null
        var brush: Brush by mutableStateOf(SolidColor(Color.Blue))
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Group {
                        Path(
                            fill = brush,
                            pathData =
                                PathData {
                                    lineTo(viewportWidth, 0f)
                                    lineTo(viewportWidth, viewportHeight)
                                    lineTo(0f, viewportHeight)
                                    close()
                                },
                        )
                    }
                }
            Image(
                painter = vectorPainter!!,
                contentDescription = null,
                modifier =
                    Modifier.testTag(testTag)
                        .size(defaultWidth * 8, defaultHeight * 2)
                        .background(Color.Red),
                contentScale = ContentScale.FillBounds,
            )
        }

        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }
        assertEquals(ImageBitmapConfig.Alpha8, vectorPainter!!.bitmapConfig)

        brush = Brush.horizontalGradient(listOf(Color.Blue, Color.Blue))
        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }
        assertEquals(ImageBitmapConfig.Argb8888, vectorPainter!!.bitmapConfig)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorScaleNonUniformly() {
        val defaultWidth = 24.dp
        val defaultHeight = 24.dp
        val testTag = "testTag"
        var vectorPainter: VectorPainter? = null
        rule.setContent {
            vectorPainter =
                rememberVectorPainter(
                    defaultWidth = defaultWidth,
                    defaultHeight = defaultHeight,
                    autoMirror = false,
                ) { viewportWidth, viewportHeight ->
                    Path(
                        fill = SolidColor(Color.Blue),
                        pathData =
                            PathData {
                                lineTo(viewportWidth, 0f)
                                lineTo(viewportWidth, viewportHeight)
                                lineTo(0f, viewportHeight)
                                close()
                            },
                    )
                }
            Image(
                painter = vectorPainter!!,
                contentDescription = null,
                modifier =
                    Modifier.testTag(testTag)
                        .size(defaultWidth * 8, defaultHeight * 2)
                        .background(Color.Red),
                contentScale = ContentScale.FillBounds,
            )
        }

        rule.onNodeWithTag(testTag).captureToImage().assertPixels { Color.Blue }
        assertEquals(ImageBitmapConfig.Alpha8, vectorPainter!!.bitmapConfig)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorChangeSize() {
        val size = mutableStateOf(200)
        val color = mutableStateOf(Color.Magenta)

        rule.setContent {
            val background =
                Modifier.background(Color.Red)
                    .paint(
                        createTestVectorPainter(size.value, color.value),
                        alignment = Alignment.TopStart,
                    )
            AtLeastSize(size = 400, modifier = background) {}
        }

        takeScreenShot(400).apply {
            assertEquals(getPixel(100, 100), Color.Magenta.toArgb())
            assertEquals(getPixel(300, 300), Color.Red.toArgb())
        }

        size.value = 400
        color.value = Color.Cyan

        takeScreenShot(400).apply {
            assertEquals(getPixel(100, 100), Color.Cyan.toArgb())
            assertEquals(getPixel(300, 300), Color.Cyan.toArgb())
        }

        size.value = 50
        color.value = Color.Yellow

        takeScreenShot(400).apply {
            assertEquals(getPixel(10, 10), Color.Yellow.toArgb())
            assertEquals(getPixel(100, 100), Color.Red.toArgb())
            assertEquals(getPixel(300, 300), Color.Red.toArgb())
        }
    }

    @Test
    fun testImageVectorCacheHit() {
        var vectorInCache = false
        rule.setContent {
            val theme = LocalContext.current.theme
            val imageVectorCache = LocalImageVectorCache.current
            imageVectorCache.clear()
            Image(painterResource(R.drawable.ic_triangle), contentDescription = null)

            vectorInCache =
                imageVectorCache[ImageVectorCache.Key(theme, R.drawable.ic_triangle)] != null
        }

        assertTrue(vectorInCache)
    }

    @Test
    fun testImageVectorCacheCleared() {
        var vectorInCache = false
        var theme: Resources.Theme? = null
        var vectorCache: ImageVectorCache? = null
        rule.setContent {
            theme = LocalContext.current.theme
            val imageVectorCache = LocalImageVectorCache.current
            imageVectorCache.clear()
            Image(painterResource(R.drawable.ic_triangle), contentDescription = null)

            vectorInCache =
                imageVectorCache[ImageVectorCache.Key(theme!!, R.drawable.ic_triangle)] != null

            vectorCache = imageVectorCache
        }

        rule.runOnUiThread {
            (rule.activity.applicationContext as Application).onTrimMemory(0)
            rule.activity.onTrimMemory(0)
        }

        val cacheCleared =
            vectorCache?.let { it[ImageVectorCache.Key(theme!!, R.drawable.ic_triangle)] == null }
                ?: false

        assertTrue("Vector was not inserted in cache after initial creation", vectorInCache)
        assertTrue("Cache was not cleared after trim memory call", cacheCleared)
    }

    @Test
    fun testImageVectorCacheMissOnConfigChange() {
        var vectorInCache = false
        var theme: Resources.Theme? = null
        var vectorCache: ImageVectorCache? = null

        rule.setContent {
            val imageVectorCache = LocalImageVectorCache.current
            theme = LocalContext.current.theme
            Image(
                painter = painterResource(R.drawable.ic_triangle_config),
                contentDescription = null,
            )
            vectorInCache =
                imageVectorCache[ImageVectorCache.Key(theme!!, R.drawable.ic_triangle_config)] !=
                    null
            vectorCache = imageVectorCache
        }

        rule.runOnIdle {
            assertTrue("Vector was not inserted in cache", vectorInCache)
            vectorCache!!.prune(ActivityInfo.CONFIG_ORIENTATION)
            val cacheMiss =
                vectorCache[ImageVectorCache.Key(theme!!, R.drawable.ic_triangle_config)] == null
            assertTrue("Vector object was not pruned on configuration change", cacheMiss)
        }
    }

    @Test
    fun testImageVectorCacheRetainedAcrossGcWhileComposed() {
        val visible = mutableStateOf(true)
        val state = mutableIntStateOf(0)
        val canary = createCanary()
        var theme: Resources.Theme? = null
        var vectorCache: ImageVectorCache? = null
        var weakPainter: WeakReference<Painter>? = null
        var painterRetainedOnRecomposition = false

        rule.setContent {
            state.intValue
            val currentTheme = LocalContext.current.theme
            val imageVectorCache = LocalImageVectorCache.current
            theme = currentTheme
            vectorCache = imageVectorCache
            Box(Modifier.size(24.dp)) {
                if (visible.value) {
                    val painter = painterResource(R.drawable.ic_triangle)
                    Image(painter = painter, contentDescription = null)
                    val previousWeakPainter = weakPainter
                    if (previousWeakPainter == null) {
                        weakPainter = WeakReference(painter)
                    } else {
                        painterRetainedOnRecomposition = previousWeakPainter.get() === painter
                    }
                }
            }
        }

        lateinit var key: ImageVectorCache.Key
        var initialGenId = -1
        rule.runOnIdle {
            key = ImageVectorCache.Key(theme!!, R.drawable.ic_triangle)
            val cached = vectorCache!![key]
            assertNotNull("Vector was not inserted in cache", cached)
            initialGenId = cached!!.genId
        }

        // Force GC while still composed and verify the exact same ImageVector stays cached.
        awaitGc { canary.get() == null }

        rule.runOnIdle {
            assertEquals(
                "Vector entry was prematurely evicted by GC while still composed",
                initialGenId,
                vectorCache!![key]?.genId,
            )
            state.intValue++
        }

        rule.runOnIdle {
            assertEquals(
                "Vector entry changed on recomposition after GC",
                initialGenId,
                vectorCache!![key]?.genId,
            )
            assertTrue(
                "VectorPainter was recreated after GC while still composed",
                painterRetainedOnRecomposition,
            )
            visible.value = false
        }

        rule.waitForIdle()
        awaitGc { weakPainter!!.get() == null && vectorCache!![key] == null }
    }

    @Test
    fun testImageVectorCacheRetainedWhileAnyComposableRemains() {
        val showFirst = mutableStateOf(true)
        val showSecond = mutableStateOf(true)
        val canary = createCanary()
        var theme: Resources.Theme? = null
        var vectorCache: ImageVectorCache? = null

        rule.setContent {
            theme = LocalContext.current.theme
            vectorCache = LocalImageVectorCache.current
            Box(Modifier.size(24.dp)) {
                if (showFirst.value) {
                    Image(
                        painter = painterResource(R.drawable.ic_triangle),
                        contentDescription = null,
                    )
                }
                if (showSecond.value) {
                    Image(
                        painter = painterResource(R.drawable.ic_triangle),
                        contentDescription = null,
                    )
                }
            }
        }

        lateinit var key: ImageVectorCache.Key
        var initialGenId = -1
        rule.runOnIdle {
            key = ImageVectorCache.Key(theme!!, R.drawable.ic_triangle)
            val cached = vectorCache!![key]
            assertNotNull("Vector was not inserted in cache", cached)
            initialGenId = cached!!.genId
            showFirst.value = false
        }

        rule.waitForIdle()
        awaitGc { canary.get() == null }

        rule.runOnIdle {
            assertEquals(
                "Vector entry was evicted while a second composable still referenced it",
                initialGenId,
                vectorCache!![key]?.genId,
            )
            showSecond.value = false
        }

        rule.waitForIdle()
        awaitGc { vectorCache!![key] == null }
    }

    @Test
    fun testImageVectorCacheGetAndPruneRemoveClearedAndConfigMismatchedEntries() {
        val cache = ImageVectorCache()
        val theme = rule.activity.theme

        fun buildVector(name: String): ImageVector =
            ImageVector.Builder(
                    name = name,
                    defaultWidth = 24.dp,
                    defaultHeight = 24.dp,
                    viewportWidth = 24f,
                    viewportHeight = 24f,
                )
                .build()

        val keyClearedOnGet = ImageVectorCache.Key(theme, 1)
        val keyClearedOnPrune = ImageVectorCache.Key(theme, 2)
        val keyOrientation = ImageVectorCache.Key(theme, 3)
        val keyLocale = ImageVectorCache.Key(theme, 4)

        val liveOrientationVector = buildVector("orientation")
        val liveLocaleVector = buildVector("locale")

        fun putUnreferenced(key: ImageVectorCache.Key, name: String): WeakReference<ImageVector> {
            val vector = buildVector(name)
            cache.put(key, vector, 0)
            return WeakReference(vector)
        }

        val refClearedOnGet = putUnreferenced(keyClearedOnGet, "clearedOnGet")
        val refClearedOnPrune = putUnreferenced(keyClearedOnPrune, "clearedOnPrune")
        cache.put(keyOrientation, liveOrientationVector, ActivityInfo.CONFIG_ORIENTATION)
        cache.put(keyLocale, liveLocaleVector, ActivityInfo.CONFIG_LOCALE)
        assertEquals(4, cache.size)

        awaitGc { refClearedOnGet.get() == null && refClearedOnPrune.get() == null }

        // get() lazily removes cleared entries while returning live entries
        assertNull(cache[keyClearedOnGet])
        assertSame(liveOrientationVector, cache[keyOrientation])
        assertEquals(3, cache.size)

        // prune() removes both cleared entries and config-mismatched live entries while keeping
        // unaffected live entries
        cache.prune(ActivityInfo.CONFIG_ORIENTATION)
        assertEquals(1, cache.size)
        assertNull(cache[keyClearedOnPrune])
        assertNull(cache[keyOrientation])
        assertSame(liveLocaleVector, cache[keyLocale])
    }

    private fun awaitGc(condition: () -> Boolean) {
        rule.waitUntil(5_000) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            condition()
        }
    }

    private fun createCanary(): WeakReference<Any> = WeakReference(Any())

    private fun Activity.rotate(rotation: Int): Boolean {
        var rotationCount = 0
        var rotateSuccess = false
        var latch: CountDownLatch? = null
        val callbacks =
            object : ComponentCallbacks2 {
                override fun onConfigurationChanged(p0: Configuration) {
                    latch?.countDown()
                }

                @Deprecated("This callback is superseded by onTrimMemory")
                override fun onLowMemory() {
                    // NO-OP
                }

                override fun onTrimMemory(p0: Int) {
                    // NO-OP
                }
            }
        application.registerComponentCallbacks(callbacks)
        try {
            while (rotationCount < 3 && !rotateSuccess) {
                latch = CountDownLatch(1)
                this.requestedOrientation = rotation
                rotateSuccess =
                    latch.await(3000, TimeUnit.MILLISECONDS) &&
                        this.requestedOrientation == rotation
                rotationCount++
            }
        } finally {
            application.unregisterComponentCallbacks(callbacks)
        }
        return rotateSuccess
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testImageVectorConfigChange() {
        if (!rule.activity.rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)) {
            Log.w(TAG, "device rotation unsuccessful")
            return
        }
        val tag = "testTag"
        try {
            rule.setContent {
                Image(
                    painterResource(R.drawable.ic_triangle_config),
                    contentDescription = null,
                    modifier = Modifier.testTag(tag),
                )
            }
            rule.onNodeWithTag(tag).captureToImage().apply {
                assertEquals(Color.Blue, toPixelMap()[width - 5, 5])
            }
        } catch (e: InterruptedException) {
            fail("Unable to verify vector asset in landscape orientation")
        } finally {
            rule.activity.rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorMirror() {
        val tag = "mirroredVector"
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Image(
                    painter = VectorMirror(20),
                    contentDescription = null,
                    modifier = Modifier.testTag(tag),
                )
            }
        }
        rule.onNodeWithTag(tag).captureToImage().toPixelMap().apply {
            assertEquals(Color.Blue, this[2, 2])
            assertEquals(Color.Blue, this[2, height - 3])
            assertEquals(Color.Blue, this[width / 2 - 3, 2])
            assertEquals(Color.Blue, this[width / 2 - 3, height - 3])

            assertEquals(Color.Red, this[width - 3, 2])
            assertEquals(Color.Red, this[width - 3, height - 3])
            assertEquals(Color.Red, this[width / 2 + 3, 2])
            assertEquals(Color.Red, this[width / 2 + 3, height - 3])
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testVectorStrokeWidth() {
        val strokeWidth = mutableStateOf(100)
        rule.setContent { VectorStroke(strokeWidth = strokeWidth.value) }
        takeScreenShot(200).apply {
            assertEquals(Color.Yellow.toArgb(), getPixel(100, 25))
            assertEquals(Color.Blue.toArgb(), getPixel(100, 75))
        }
        rule.runOnUiThread { strokeWidth.value = 200 }
        rule.waitForIdle()
        takeScreenShot(200).apply {
            assertEquals(Color.Yellow.toArgb(), getPixel(100, 25))
            assertEquals(Color.Yellow.toArgb(), getPixel(100, 75))
        }
    }

    @Composable
    private fun VectorTint(
        size: Int = 200,
        minimumSize: Int = size,
        alignment: Alignment = Alignment.Center,
    ) {
        val background =
            Modifier.paint(
                createTestVectorPainter(size),
                colorFilter = ColorFilter.tint(Color.Cyan),
                alignment = alignment,
            )
        AtLeastSize(size = minimumSize, modifier = background) {}
    }

    @Composable
    private fun createTestVectorPainter(
        size: Int = 200,
        tintColor: Color = Color.Unspecified,
    ): VectorPainter {
        val sizePx = size.toFloat()
        val sizeDp = (size / LocalDensity.current.density).dp
        return rememberVectorPainter(
            defaultWidth = sizeDp,
            defaultHeight = sizeDp,
            autoMirror = false,
            content = { _, _ ->
                Path(
                    pathData =
                        PathData {
                            lineTo(sizePx, 0.0f)
                            lineTo(sizePx, sizePx)
                            lineTo(0.0f, sizePx)
                            close()
                        },
                    fill = SolidColor(Color.Black),
                )
            },
            tintColor = tintColor,
        )
    }

    @Composable
    private fun VectorClip(
        size: Int = 200,
        minimumSize: Int = size,
        alignment: Alignment = Alignment.Center,
    ) {
        val sizePx = size.toFloat()
        val sizeDp = (size / LocalDensity.current.density).dp
        val background =
            Modifier.paint(
                rememberVectorPainter(
                    defaultWidth = sizeDp,
                    defaultHeight = sizeDp,
                    autoMirror = false,
                ) { _, _ ->
                    Path(
                        // Cyan background.
                        pathData =
                            PathData {
                                lineTo(sizePx, 0.0f)
                                lineTo(sizePx, sizePx)
                                lineTo(0.0f, sizePx)
                                close()
                            },
                        fill = SolidColor(Color.Cyan),
                    )
                    Group(
                        // Only show the top half...
                        clipPathData =
                            PathData {
                                lineTo(sizePx, 0.0f)
                                lineTo(sizePx, sizePx / 2)
                                lineTo(0.0f, sizePx / 2)
                                close()
                            },
                        // And rotate it, resulting in the bottom half being black.
                        pivotX = sizePx / 2,
                        pivotY = sizePx / 2,
                        rotation = 180f,
                    ) {
                        Path(
                            pathData =
                                PathData {
                                    lineTo(sizePx, 0.0f)
                                    lineTo(sizePx, sizePx)
                                    lineTo(0.0f, sizePx)
                                    close()
                                },
                            fill = SolidColor(Color.Black),
                        )
                    }
                },
                alignment = alignment,
            )
        AtLeastSize(size = minimumSize, modifier = background) {}
    }

    @Composable
    private fun VectorTrim(
        size: Int = 200,
        minimumSize: Int = size,
        alignment: Alignment = Alignment.Center,
    ) {
        val sizePx = size.toFloat()
        val sizeDp = (size / LocalDensity.current.density).dp
        val background =
            Modifier.paint(
                rememberVectorPainter(
                    defaultWidth = sizeDp,
                    defaultHeight = sizeDp,
                    autoMirror = false,
                ) { _, _ ->
                    Path(
                        pathData =
                            PathData {
                                lineTo(sizePx, 0.0f)
                                lineTo(sizePx, sizePx)
                                lineTo(0.0f, sizePx)
                                close()
                            },
                        fill = SolidColor(Color.Blue),
                    )
                    // A thick stroke
                    Path(
                        pathData =
                            PathData {
                                moveTo(0.0f, sizePx / 2)
                                lineTo(sizePx, sizePx / 2)
                            },
                        stroke = SolidColor(Color.Yellow),
                        strokeLineWidth = sizePx / 2,
                        trimPathStart = 0.25f,
                        trimPathEnd = 0.75f,
                        trimPathOffset = 0.5f,
                    )
                },
                alignment = alignment,
            )
        AtLeastSize(size = minimumSize, modifier = background) {}
    }

    @Composable
    private fun VectorStroke(
        size: Int = 200,
        strokeWidth: Int = 100,
        minimumSize: Int = size,
        alignment: Alignment = Alignment.Center,
    ) {
        val sizePx = size.toFloat()
        val sizeDp = (size / LocalDensity.current.density).dp
        val strokeWidthPx = strokeWidth.toFloat()
        val background =
            Modifier.paint(
                rememberVectorPainter(
                    defaultWidth = sizeDp,
                    defaultHeight = sizeDp,
                    autoMirror = false,
                ) { _, _ ->
                    Path(
                        pathData =
                            PathData {
                                lineTo(sizePx, 0.0f)
                                lineTo(sizePx, sizePx)
                                lineTo(0.0f, sizePx)
                                close()
                            },
                        fill = SolidColor(Color.Blue),
                    )
                    // A thick stroke
                    Path(
                        pathData =
                            PathData {
                                moveTo(0.0f, 0.0f)
                                lineTo(sizePx, 0.0f)
                            },
                        stroke = SolidColor(Color.Yellow),
                        strokeLineWidth = strokeWidthPx,
                    )
                },
                alignment = alignment,
            )
        AtLeastSize(size = minimumSize, modifier = background) {}
    }

    @Composable
    private fun VectorMirror(size: Int): VectorPainter {
        val sizePx = size.toFloat()
        val sizeDp = (size / LocalDensity.current.density).dp
        return rememberVectorPainter(
            defaultWidth = sizeDp,
            defaultHeight = sizeDp,
            autoMirror = true,
        ) { _, _ ->
            Path(
                pathData =
                    PathData {
                        lineTo(sizePx / 2, 0f)
                        lineTo(sizePx / 2, sizePx)
                        lineTo(0f, sizePx)
                        close()
                    },
                fill = SolidColor(Color.Red),
            )

            Path(
                pathData =
                    PathData {
                        moveTo(sizePx / 2, 0f)
                        lineTo(sizePx, 0f)
                        lineTo(sizePx, sizePx)
                        lineTo(sizePx / 2, sizePx)
                        close()
                    },
                fill = SolidColor(Color.Blue),
            )
        }
    }

    @Test
    fun testVectorPainterCacheHit() {
        val imageVector = Icons.Default.Add
        var cache: GraphicsResourceCache? = null
        var cacheKeyAlpha8: VectorDrawCacheKey? = null
        rule.setContent {
            cache = LocalGraphicsResourceCache.current
            val density = LocalDensity.current
            cache?.clear()

            val sizePxInt = with(density) { 24.dp.roundToPx() }

            cacheKeyAlpha8 =
                VectorDrawCacheKey(
                    genId = imageVector.genId,
                    densityBits = density.density.toBits(),
                    width = sizePxInt,
                    height = sizePxInt,
                    config = ImageBitmapConfig.Alpha8,
                )

            Image(
                painter = rememberVectorPainter(image = imageVector),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
        }

        rule.waitForIdle()
        assertTrue(cache?.contains(cacheKeyAlpha8!!) == true)
    }

    @Test
    fun testVectorPainterCacheCleared() {

        val icon = Icons.Default.Add

        var cache: GraphicsResourceCache? = null
        var cacheKeyAlpha8: VectorDrawCacheKey? = null
        rule.setContent {
            cache = LocalGraphicsResourceCache.current
            val density = LocalDensity.current

            val sizePxInt = with(density) { 24.dp.roundToPx() }

            cacheKeyAlpha8 =
                VectorDrawCacheKey(
                    genId = icon.genId,
                    densityBits = density.density.toBits(),
                    width = sizePxInt,
                    height = sizePxInt,
                    config = ImageBitmapConfig.Alpha8,
                )

            Image(
                painter = rememberVectorPainter(image = icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
        }

        rule.waitForIdle()
        val resourceInCache = cache?.contains(cacheKeyAlpha8!!) == true
        assertTrue("Vector was not inserted in cache after initial creation", resourceInCache)

        rule.runOnUiThread {
            (rule.activity.applicationContext as Application).onTrimMemory(0)
            rule.activity.onTrimMemory(0)
        }

        val cacheCleared = (cache?.contains(cacheKeyAlpha8!!) != true)

        assertTrue("Cache was not cleared after trim memory call", cacheCleared)
    }

    @Test
    fun testVectorCacheSharedAcrossRecyclerViewItems() {

        val capturedCaches =
            java.util.Collections.synchronizedList(mutableListOf<GraphicsResourceCache?>())

        rule.runOnUiThread {
            val activity = rule.activity
            val recyclerView =
                androidx.recyclerview.widget.RecyclerView(activity).apply {
                    layoutManager = androidx.recyclerview.widget.LinearLayoutManager(activity)

                    adapter =
                        object :
                            androidx.recyclerview.widget.RecyclerView.Adapter<
                                androidx.recyclerview.widget.RecyclerView.ViewHolder
                            >() {
                            override fun onCreateViewHolder(
                                parent: android.view.ViewGroup,
                                viewType: Int,
                            ): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                                return object :
                                    androidx.recyclerview.widget.RecyclerView.ViewHolder(
                                        androidx.compose.ui.platform.ComposeView(parent.context)
                                    ) {}
                            }

                            override fun onBindViewHolder(
                                holder: androidx.recyclerview.widget.RecyclerView.ViewHolder,
                                position: Int,
                            ) {
                                (holder.itemView as androidx.compose.ui.platform.ComposeView)
                                    .setContent {
                                        val painter = painterResource(R.drawable.ic_triangle)
                                        val cache = LocalGraphicsResourceCache.current
                                        androidx.compose.runtime.SideEffect {
                                            capturedCaches.add(cache)
                                        }

                                        Image(painter, contentDescription = null)
                                    }
                            }

                            override fun getItemCount(): Int = 2
                        }
                }
            activity.setContentView(recyclerView)
        }

        rule.waitForIdle()

        assertEquals("Should have bound 2 items", 2, capturedCaches.size)

        val cache1 = capturedCaches[0]
        val cache2 = capturedCaches[1]

        assertSame(
            cache1,
            cache2,
            "Different ComposeViews in RecyclerView should share the same GraphicsResourceCache",
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testLazyVectorTreeDeferredUntilDrawAndSkippedOnCacheHit() {
        val imageVector =
            ImageVector.Builder(
                    name = "lazyTreeTest",
                    defaultWidth = 24.dp,
                    defaultHeight = 24.dp,
                    viewportWidth = 24f,
                    viewportHeight = 24f,
                )
                .addPath(
                    pathData =
                        PathData {
                            lineTo(24f, 0f)
                            lineTo(24f, 24f)
                            lineTo(0f, 24f)
                            close()
                        },
                    fill = SolidColor(Color.Blue),
                )
                .build()

        var painter1InitializedDuringComposition = true
        var painter2InitializedDuringComposition = true
        var painter1: VectorPainter? = null
        var painter2: VectorPainter? = null
        var showSecond by mutableStateOf(false)
        var secondSizeDp by mutableStateOf(24.dp)
        val secondTag = "secondLazyVector"

        rule.setContent {
            val p1 = rememberVectorPainter(imageVector)
            if (painter1 == null) {
                painter1 = p1
                painter1InitializedDuringComposition = p1.vector.isRootInitialized
            }
            Image(painter = p1, contentDescription = null, modifier = Modifier.size(24.dp))

            if (showSecond) {
                val p2 = rememberVectorPainter(imageVector)
                if (painter2 == null) {
                    painter2 = p2
                    painter2InitializedDuringComposition = p2.vector.isRootInitialized
                }
                Image(
                    painter = p2,
                    contentDescription = null,
                    modifier = Modifier.testTag(secondTag).size(secondSizeDp).background(Color.Red),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }

        rule.waitForIdle()
        assertFalse(
            "Vector tree should not be initialized during composition before draw",
            painter1InitializedDuringComposition,
        )
        assertTrue(
            "First painter should initialize vector tree on DrawCache miss",
            painter1!!.vector.isRootInitialized,
        )
        assertEquals(ImageBitmapConfig.Alpha8, painter1!!.bitmapConfig)

        showSecond = true
        rule.waitForIdle()

        assertFalse(
            "Second painter should not initialize vector tree during composition",
            painter2InitializedDuringComposition,
        )
        rule.onNodeWithTag(secondTag).captureToImage().assertPixels { Color.Blue }
        assertFalse(
            "Second painter hitting shared DrawCache should never build GroupComponent/PathComponent tree",
            painter2!!.vector.isRootInitialized,
        )
        assertEquals(ImageBitmapConfig.Alpha8, painter2!!.bitmapConfig)

        // Resizing after first draw detaches from shared cache and materializes the tree on demand
        secondSizeDp = 48.dp
        rule.waitForIdle()
        rule.onNodeWithTag(secondTag).captureToImage().assertPixels { Color.Blue }
        assertTrue(
            "Resized painter should materialize vector tree when rendering private DrawCache",
            painter2!!.vector.isRootInitialized,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun testLazyVectorTreeMultiColorArgb8888SkippedOnCacheHit() {
        val imageVector =
            ImageVector.Builder(
                    name = "lazyMultiColorTreeTest",
                    defaultWidth = 24.dp,
                    defaultHeight = 24.dp,
                    viewportWidth = 24f,
                    viewportHeight = 24f,
                )
                .addPath(
                    pathData =
                        PathData {
                            lineTo(12f, 0f)
                            lineTo(12f, 24f)
                            lineTo(0f, 24f)
                            close()
                        },
                    fill = SolidColor(Color.Blue),
                )
                .addPath(
                    pathData =
                        PathData {
                            moveTo(12f, 0f)
                            lineTo(24f, 0f)
                            lineTo(24f, 24f)
                            lineTo(12f, 24f)
                            close()
                        },
                    fill = SolidColor(Color.Green),
                )
                .build()

        var painter1: VectorPainter? = null
        var painter2: VectorPainter? = null
        var showSecond by mutableStateOf(false)
        val secondTag = "secondLazyMultiColorVector"

        rule.setContent {
            Row {
                val p1 = rememberVectorPainter(imageVector)
                if (painter1 == null) painter1 = p1
                Image(painter = p1, contentDescription = null, modifier = Modifier.size(24.dp))

                if (showSecond) {
                    val p2 = rememberVectorPainter(imageVector)
                    if (painter2 == null) painter2 = p2
                    Image(
                        painter = p2,
                        contentDescription = null,
                        modifier = Modifier.testTag(secondTag).size(24.dp).background(Color.Red),
                        contentScale = ContentScale.FillBounds,
                    )
                }
            }
        }

        rule.waitForIdle()
        assertTrue(painter1!!.vector.isRootInitialized)
        assertEquals(ImageBitmapConfig.Argb8888, painter1!!.bitmapConfig)

        showSecond = true
        rule.waitForIdle()

        val pixelMap = rule.onNodeWithTag(secondTag).captureToImage().toPixelMap()
        assertEquals(Color.Blue, pixelMap[pixelMap.width / 4, pixelMap.height / 2])
        assertEquals(Color.Green, pixelMap[(pixelMap.width * 3) / 4, pixelMap.height / 2])
        assertFalse(
            "Second multi-color painter hitting shared DrawCache should not materialize root",
            painter2!!.vector.isRootInitialized,
        )
        assertEquals(ImageBitmapConfig.Argb8888, painter2!!.bitmapConfig)
    }

    @Test
    fun testLazyPathComponentAllocationsAndFillType() {
        val bitmap = ImageBitmap(40, 40)
        val canvas = Canvas(bitmap)
        val drawScope = CanvasDrawScope()

        // 1. Path with no fill and no stroke (e.g. transparent bounding box path) never allocates
        val emptyBrushPath =
            PathComponent().apply {
                pathData = PathData {
                    moveTo(0f, 0f)
                    lineTo(40f, 0f)
                    lineTo(40f, 40f)
                    lineTo(0f, 40f)
                    close()
                }
            }
        assertFalse(emptyBrushPath.hasAllocatedPath)
        assertFalse(emptyBrushPath.hasAllocatedRenderPath)
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            with(emptyBrushPath) { draw() }
        }
        assertFalse(emptyBrushPath.hasAllocatedPath)
        assertFalse(emptyBrushPath.hasAllocatedRenderPath)

        // Assigning a fill later without changing pathData must still populate and render the path.
        emptyBrushPath.fill = SolidColor(Color.Blue)
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(emptyBrushPath) { draw() }
        }
        assertTrue(emptyBrushPath.hasAllocatedPath)
        assertFalse(emptyBrushPath.hasAllocatedRenderPath)
        assertEquals(Color.Blue, bitmap.toPixelMap()[20, 20])

        // 1b. Stroke-only path (fill == null, stroke != null) also allocates and renders on draw.
        val strokeOnlyPath =
            PathComponent().apply {
                stroke = SolidColor(Color.Blue)
                strokeLineWidth = 8f
                pathData = PathData {
                    moveTo(0f, 20f)
                    lineTo(40f, 20f)
                }
            }
        assertFalse(strokeOnlyPath.hasAllocatedPath)
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(strokeOnlyPath) { draw() }
        }
        assertTrue(strokeOnlyPath.hasAllocatedPath)
        assertFalse(strokeOnlyPath.hasAllocatedRenderPath)
        assertEquals(Color.Blue, bitmap.toPixelMap()[20, 20])

        // 2. Non-trimmed path allocates only 1 Path (no separate renderPath) and preserves EvenOdd
        val evenOddPath =
            PathComponent().apply {
                pathFillType = PathFillType.EvenOdd
                fill = SolidColor(Color.Green)
                pathData = PathData {
                    // Outer 40x40 square
                    moveTo(0f, 0f)
                    lineTo(40f, 0f)
                    lineTo(40f, 40f)
                    lineTo(0f, 40f)
                    close()
                    // Inner 20x20 hole (same winding, cut out by EvenOdd)
                    moveTo(10f, 10f)
                    lineTo(30f, 10f)
                    lineTo(30f, 30f)
                    lineTo(10f, 30f)
                    close()
                }
            }
        assertFalse(evenOddPath.hasAllocatedPath)
        assertFalse(evenOddPath.hasAllocatedRenderPath)

        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(evenOddPath) { draw() }
        }
        assertTrue(evenOddPath.hasAllocatedPath)
        assertFalse(evenOddPath.hasAllocatedRenderPath)
        val pixels = bitmap.toPixelMap()
        assertEquals(Color.Green, pixels[5, 5])
        assertEquals(Color.Red, pixels[20, 20])

        // 3. Enabling trimPath allocates renderPath lazily; restoring untrimmed reuses single path
        // while keeping PathFillType.EvenOdd intact
        evenOddPath.trimPathStart = 0.1f
        evenOddPath.trimPathEnd = 0.9f
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            with(evenOddPath) { draw() }
        }
        assertTrue(evenOddPath.hasAllocatedRenderPath)

        evenOddPath.trimPathStart = DefaultTrimPathStart
        evenOddPath.trimPathEnd = DefaultTrimPathEnd
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(evenOddPath) { draw() }
        }
        assertFalse(evenOddPath.hasAllocatedRenderPath)
        val restoredPixels = bitmap.toPixelMap()
        assertEquals(Color.Green, restoredPixels[5, 5])
        assertEquals(Color.Red, restoredPixels[20, 20])
    }

    @Test
    fun testGroupComponentIdentityTransformFastPath() {
        val bitmap = ImageBitmap(40, 40)
        val canvas = Canvas(bitmap)
        val drawScope = CanvasDrawScope()

        // 20x20 square in the top-left quadrant: [0, 20] x [0, 20]
        val topLeftSquare =
            PathComponent().apply {
                fill = SolidColor(Color.Blue)
                pathData = PathData {
                    moveTo(0f, 0f)
                    lineTo(20f, 0f)
                    lineTo(20f, 20f)
                    lineTo(0f, 20f)
                    close()
                }
            }
        val group = GroupComponent().apply { insertAt(0, topLeftSquare) }

        // 1. Identity transform skips Matrix allocation and renders children in top-left quadrant.
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(group) { draw() }
        }
        assertFalse(group.hasAllocatedMatrix)
        bitmap.toPixelMap().let { pixels ->
            assertEquals(Color.Blue, pixels[10, 10])
            assertEquals(Color.Red, pixels[30, 10])
        }

        // 2. Identity transform with non-empty clipPathData clips without allocating Matrix, and
        // clearing clipPathData stops applying the stale clipPath.
        group.clipPathData = PathData {
            moveTo(0f, 0f)
            lineTo(10f, 0f)
            lineTo(10f, 20f)
            lineTo(0f, 20f)
            close()
        }
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(group) { draw() }
        }
        assertFalse(group.hasAllocatedMatrix)
        bitmap.toPixelMap().let { pixels ->
            assertEquals(Color.Blue, pixels[5, 10])
            assertEquals(Color.Red, pixels[15, 10])
        }

        group.clipPathData = EmptyPath
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(group) { draw() }
        }
        assertFalse(group.hasAllocatedMatrix)
        bitmap.toPixelMap().let { pixels ->
            assertEquals(Color.Blue, pixels[5, 10])
            assertEquals(Color.Blue, pixels[15, 10])
        }

        // 2b. Non-zero pivot with identity rotation/scale/translation still skips Matrix
        // allocation.
        group.pivotX = 20f
        group.pivotY = 20f
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(group) { draw() }
        }
        assertFalse(group.hasAllocatedMatrix)
        bitmap.toPixelMap().let { pixels ->
            assertEquals(Color.Blue, pixels[10, 10])
            assertEquals(Color.Red, pixels[30, 10])
        }

        // 3. Non-identity transform allocates Matrix and rotates top-left quadrant to top-right.
        group.rotation = 90f
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(group) { draw() }
        }
        assertTrue(group.hasAllocatedMatrix)
        bitmap.toPixelMap().let { pixels ->
            assertEquals(Color.Red, pixels[10, 10])
            assertEquals(Color.Blue, pixels[30, 10])
        }

        // 4. Returning to default identity values must not apply the stale groupMatrix.
        group.rotation = DefaultRotation
        group.pivotX = DefaultPivotX
        group.pivotY = DefaultPivotY
        drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(40f, 40f)) {
            drawRect(Color.Red)
            with(group) { draw() }
        }
        bitmap.toPixelMap().let { pixels ->
            assertEquals(Color.Blue, pixels[10, 10])
            assertEquals(Color.Red, pixels[30, 10])
        }
    }

    // captureToImage() requires API level 26
    @RequiresApi(Build.VERSION_CODES.O)
    private fun takeScreenShot(width: Int, height: Int = width): Bitmap {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Assert.assertEquals(width, bitmap.width)
        Assert.assertEquals(height, bitmap.height)
        return bitmap
    }

    private val TAG = "VectorTest"
}

class RotationActivity() : ComponentActivity()
