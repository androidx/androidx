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

package androidx.xr.glimmer

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.xr.glimmer.testutils.captureToImage
import androidx.xr.glimmer.testutils.toIntArray
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
// The expected min sdk is 35, but we test on 33 for wider device coverage (some APIs are not
// available below 33)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class CircularProgressIndicatorTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun determinate_progress() {
        val progress = mutableFloatStateOf(0f)
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(
                progress = { progress.floatValue },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))

        rule.runOnIdle { progress.floatValue = 0.5f }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f))
    }

    @Test
    fun determinate_progressIsCoercedInBounds() {
        val progress = mutableFloatStateOf(-1f)
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(
                progress = { progress.floatValue },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))

        rule.runOnIdle { progress.floatValue = 1.5f }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
    }

    @Test
    fun determinate_nanProgress() {
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(
                progress = { Float.NaN },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))
    }

    @Test
    fun determinate_defaultSize() {
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(progress = { 0f }, modifier = Modifier.testTag(IndicatorTag))
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
    }

    @Test
    fun determinate_modifierOverridesDefaultSize() {
        rule.setGlimmerThemeContent {
            Box(Modifier.size(100.dp)) {
                CircularProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.testTag(IndicatorTag).fillMaxSize(),
                    trackColor = Color.Red,
                )
            }
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(100.dp)
            .assertHeightIsEqualTo(100.dp)
            .assertLeftEdgeColor(Color.Red)
    }

    @Test
    fun determinate_defaultTrackColor_isLowEmphasisContentColor() {
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(progress = { 0f }, modifier = Modifier.testTag(IndicatorTag))
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertLeftEdgeColor(calculateLowEmphasisContentColor(Color.White))
    }

    @Test
    fun determinate_defaultTrackColor_followsContentColor() {
        rule.setGlimmerThemeContent {
            Box(Modifier.contentColorProvider(Color.Black)) {
                CircularProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.testTag(IndicatorTag),
                )
            }
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertLeftEdgeColor(calculateLowEmphasisContentColor(Color.Black))
    }

    @Test
    fun determinate_trackColor() {
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(
                progress = { 0f },
                modifier = Modifier.testTag(IndicatorTag),
                trackColor = Color.Red,
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertLeftEdgeColor(Color.Red)
    }

    @Test
    fun determinate_rtl_sweepsClockwiseFromTop() {
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                CircularProgressIndicator(
                    progress = { 0.25f },
                    modifier = Modifier.testTag(IndicatorTag),
                    color = Color.Blue,
                    trackColor = Color.Red,
                )
            }
        }

        val strokeWidthPx =
            with(rule.density) { CircularProgressIndicatorDefaults.StrokeWidth.toPx() }
        val inset = (strokeWidthPx / 2).toInt()
        val pixelMap = rule.onNodeWithTag(IndicatorTag).captureToImage().toPixelMap()
        val centerX = pixelMap.width / 2
        val centerY = pixelMap.height / 2
        assertThat(pixelMap[centerX, inset]).isEqualTo(Color.Blue)
        assertThat(pixelMap[pixelMap.width - inset - 1, centerY]).isEqualTo(Color.Blue)
        assertThat(pixelMap[centerX, pixelMap.height - inset - 1]).isEqualTo(Color.Red)
        assertThat(pixelMap[inset, centerY]).isEqualTo(Color.Red)
    }

    @Test
    fun indeterminate_progress() {
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
    }

    @Test
    fun indeterminate_defaultSize() {
        rule.setGlimmerThemeContent {
            CircularProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
    }

    @Test
    fun indeterminate_defaultTrackColor_followsContentColor() {
        rule.mainClock.autoAdvance = false
        rule.setGlimmerThemeContent {
            Box(Modifier.contentColorProvider(Color.Black)) {
                CircularProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
            }
        }

        rule.mainClock.advanceTimeByFrame()

        rule
            .onNodeWithTag(IndicatorTag)
            .assertLeftEdgeColor(calculateLowEmphasisContentColor(Color.Black))
    }

    @Test
    fun wavyDeterminate_progress() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { 0.3f },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0.3f, 0f..1f))
    }

    @Test
    fun wavyDeterminate_progressIsCoercedInBounds() {
        val progress = mutableFloatStateOf(-1f)
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { progress.floatValue },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))

        rule.runOnIdle { progress.floatValue = 1.5f }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
    }

    @Test
    fun wavyDeterminate_nanProgress() {
        val progress = mutableFloatStateOf(Float.NaN)
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { progress.floatValue },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)

        rule.runOnIdle { progress.floatValue = Float.POSITIVE_INFINITY }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
    }

    @Test
    fun wavyDeterminate_indeterminateToDeterminateHandoff() {
        rule.mainClock.autoAdvance = false
        val progress = mutableFloatStateOf(Float.NaN)
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { progress.floatValue },
                modifier = Modifier.testTag(IndicatorTag),
                color = Color.Blue,
                trackColor = Color.Red,
            )
        }

        rule.mainClock.advanceTimeByFrame()

        rule
            .onNodeWithTag(IndicatorTag)
            .assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
            .assertLeftEdgeColor(Color.Red)

        rule.mainClock.advanceTimeBy(300)
        rule.runOnIdle { progress.floatValue = 1f }
        rule.mainClock.advanceTimeBy(3000)

        val node = rule.onNodeWithTag(IndicatorTag)
        node.assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
        val pixels = node.captureToImage().toIntArray()
        assertThat(pixels.asList()).contains(Color.Blue.toArgb())
        assertThat(pixels.asList()).doesNotContain(Color.Red.toArgb())
    }

    @Test
    fun wavyDeterminate_defaultSize() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { 0f },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
    }

    @Test
    fun wavyDeterminate_strokeWidthDoesNotChangeSize() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { 0f },
                modifier = Modifier.testTag(IndicatorTag),
                strokeWidth = 10.dp,
            )
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
    }

    @Test
    fun wavyDeterminate_color() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { 1f },
                modifier = Modifier.testTag(IndicatorTag),
                color = Color.Blue,
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertLeftEdgeColor(Color.Blue)
    }

    @Test
    fun wavyDeterminate_trackColor() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { 0f },
                modifier = Modifier.testTag(IndicatorTag),
                trackColor = Color.Red,
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertLeftEdgeColor(Color.Red)
    }

    @Test
    fun wavyDeterminate_defaultTrackColor_followsContentColor() {
        rule.setGlimmerThemeContent {
            Box(Modifier.contentColorProvider(Color.Black)) {
                CircularWavyProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.testTag(IndicatorTag),
                )
            }
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertLeftEdgeColor(calculateLowEmphasisContentColor(Color.Black))
    }

    @Test
    fun wavyDeterminate_recomposition_strokeWidth() {
        var strokeWidth by mutableStateOf(6.dp)
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(
                progress = { 0f },
                modifier = Modifier.testTag(IndicatorTag),
                strokeWidth = strokeWidth,
            )
        }

        val initialImage = rule.onNodeWithTag(IndicatorTag).captureToImage()
        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)

        rule.runOnIdle { strokeWidth = 12.dp }

        val updatedImage = rule.onNodeWithTag(IndicatorTag).captureToImage()
        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
        assertThat(updatedImage.toIntArray()).isNotEqualTo(initialImage.toIntArray())
    }

    @Test
    fun wavyDeterminate_recomposition_wavelength() {
        rule.mainClock.autoAdvance = false
        var wavelength by mutableStateOf(15.dp)
        rule.setGlimmerThemeContent {
            Column {
                CircularWavyProgressIndicator(
                    progress = { 0.5f },
                    modifier = Modifier.testTag(ControlIndicatorTag),
                    wavelength = 15.dp,
                )
                CircularWavyProgressIndicator(
                    progress = { 0.5f },
                    modifier = Modifier.testTag(IndicatorTag),
                    wavelength = wavelength,
                )
            }
        }

        rule.mainClock.advanceTimeByFrame()
        assertThat(rule.onNodeWithTag(IndicatorTag).captureToImage().toIntArray())
            .isEqualTo(rule.onNodeWithTag(ControlIndicatorTag).captureToImage().toIntArray())

        rule.runOnIdle { wavelength = 30.dp }
        rule.mainClock.advanceTimeByFrame()

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
        assertThat(rule.onNodeWithTag(IndicatorTag).captureToImage().toIntArray())
            .isNotEqualTo(rule.onNodeWithTag(ControlIndicatorTag).captureToImage().toIntArray())
    }

    @Test
    fun wavyDeterminate_rtl_sweepsClockwiseFromTop() {
        rule.mainClock.autoAdvance = false
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                CircularWavyProgressIndicator(
                    progress = { 0.25f },
                    modifier = Modifier.testTag(IndicatorTag),
                    color = Color.Blue,
                    trackColor = Color.Red,
                )
            }
        }

        rule.mainClock.advanceTimeByFrame()

        val strokeWidthPx =
            with(rule.density) { CircularWavyProgressIndicatorDefaults.StrokeWidth.toPx() }
        val inset = (strokeWidthPx / 2).toInt()
        val axisMargin = (strokeWidthPx * 1.5f).toInt()
        val pixelMap = rule.onNodeWithTag(IndicatorTag).captureToImage().toPixelMap()
        val centerX = pixelMap.width / 2
        val centerY = pixelMap.height / 2
        var topRightHasProgress = false
        var topRightHasTrack = false
        for (y in 0 until centerY - axisMargin) {
            for (x in centerX + axisMargin until pixelMap.width) {
                val pixel = pixelMap[x, y]
                if (pixel == Color.Blue) topRightHasProgress = true
                if (pixel == Color.Red) topRightHasTrack = true
            }
        }
        var topLeftHasProgress = false
        var topLeftHasTrack = false
        for (y in 0 until centerY - axisMargin) {
            for (x in 0 until centerX - axisMargin) {
                val pixel = pixelMap[x, y]
                if (pixel == Color.Blue) topLeftHasProgress = true
                if (pixel == Color.Red) topLeftHasTrack = true
            }
        }
        assertThat(topRightHasProgress).isTrue()
        assertThat(topRightHasTrack).isFalse()
        assertThat(topLeftHasTrack).isTrue()
        assertThat(topLeftHasProgress).isFalse()
        assertThat(pixelMap[centerX, pixelMap.height - inset - 1]).isEqualTo(Color.Red)
        assertThat(pixelMap[inset, centerY]).isEqualTo(Color.Red)
    }

    @Test
    fun wavyIndeterminate_progress() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
    }

    @Test
    fun wavyIndeterminate_defaultSize() {
        rule.setGlimmerThemeContent {
            CircularWavyProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(ExpectedDefaultSize)
            .assertHeightIsEqualTo(ExpectedDefaultSize)
    }

    @Test
    fun wavyIndeterminate_defaultTrackColor_followsContentColor() {
        rule.mainClock.autoAdvance = false
        rule.setGlimmerThemeContent {
            Box(Modifier.contentColorProvider(Color.Black)) {
                CircularWavyProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
            }
        }

        rule.mainClock.advanceTimeByFrame()

        rule
            .onNodeWithTag(IndicatorTag)
            .assertLeftEdgeColor(calculateLowEmphasisContentColor(Color.Black))
    }

    /**
     * Asserts that the pixel at the left edge of the indicator is [expected], used for either the
     * indicator color (at full progress) or the track color (at zero progress, or at indeterminate
     * start before the arc reaches the left edge).
     */
    private fun SemanticsNodeInteraction.assertLeftEdgeColor(expected: Color) {
        val strokeWidthPx =
            with(rule.density) { CircularProgressIndicatorDefaults.StrokeWidth.toPx() }
        val color =
            captureToImage().toPixelMap().run { get((strokeWidthPx / 2).toInt(), height / 2) }
        assertThat(color).isEqualTo(expected)
    }
}

private const val IndicatorTag = "indicator"

private const val ControlIndicatorTag = "control_indicator"

private val ExpectedDefaultSize = 60.dp
