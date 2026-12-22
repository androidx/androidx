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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.Density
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
class LinearProgressIndicatorTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun determinate_progress() {
        val progress = mutableFloatStateOf(0f)
        rule.setGlimmerThemeContent {
            LinearProgressIndicator(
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
            LinearProgressIndicator(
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
            LinearProgressIndicator(
                progress = { Float.NaN },
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))
    }

    @Test
    fun determinate_defaultSize() {
        setContentInContainer { LinearProgressIndicator(progress = { 0f }) }
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultHeight)
    }

    @Test
    fun determinate_modifierOverridesDefaultWidth() {
        rule.setGlimmerThemeContent {
            Box(Modifier.width(200.dp)) {
                LinearProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.testTag(IndicatorTag).fillMaxWidth(),
                )
            }
        }

        rule.onNodeWithTag(IndicatorTag).assertWidthIsEqualTo(200.dp)
    }

    @Test
    fun determinate_defaultTrackColor_isLowEmphasisContentColor() {
        setContentInContainer { LinearProgressIndicator(progress = { 0f }) }
            .assertCenterColor(calculateLowEmphasisContentColor(Color.White))
    }

    @Test
    fun determinate_defaultTrackColor_followsContentColor() {
        setContentInContainer {
                Box(Modifier.contentColorProvider(Color.Black)) {
                    LinearProgressIndicator(progress = { 0f })
                }
            }
            .assertCenterColor(calculateLowEmphasisContentColor(Color.Black))
    }

    @Test
    fun determinate_trackColor() {
        setContentInContainer { LinearProgressIndicator(progress = { 0f }, trackColor = Color.Red) }
            .assertCenterColor(Color.Red)
    }

    @Test
    fun determinate_rtl_fillsFromRightEdge() {
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(Modifier.wrapContentSize(unbounded = true)) {
                    Box(Modifier.testTag(ContainerTag)) {
                        LinearProgressIndicator(
                            progress = { 0.25f },
                            color = Color.Red,
                            trackColor = Color.Blue,
                        )
                    }
                }
            }
        }

        val pixels = rule.onNodeWithTag(ContainerTag).captureToImage().toPixelMap()
        val centerY = pixels.height / 2
        assertThat(pixels.width).isEqualTo(360)
        assertThat(pixels[40, centerY]).isEqualTo(Color.Blue)
        assertThat(pixels[96, centerY]).isEqualTo(Color.Blue)
        assertThat(pixels[264, centerY]).isEqualTo(Color.Black)
        assertThat(pixels[320, centerY]).isEqualTo(Color.Red)
    }

    @Test
    fun indeterminate_progress() {
        rule.setGlimmerThemeContent {
            LinearProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
    }

    @Test
    fun indeterminate_defaultSize() {
        val indicator = setContentInContainer { LinearProgressIndicator() }

        indicator
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultHeight)
    }

    @Test
    fun indeterminate_defaultTrackColor_followsContentColor() {
        rule.mainClock.autoAdvance = false
        val container = setContentInContainer {
            Box(Modifier.contentColorProvider(Color.Black)) { LinearProgressIndicator() }
        }

        rule.mainClock.advanceTimeByFrame()

        container.assertCenterColor(calculateLowEmphasisContentColor(Color.Black))
    }

    @Test
    fun wavyDeterminate_progress() {
        rule.setGlimmerThemeContent {
            LinearWavyProgressIndicator(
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
            LinearWavyProgressIndicator(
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
            LinearWavyProgressIndicator(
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
        val container = setContentInContainer {
            LinearWavyProgressIndicator(
                progress = { progress.floatValue },
                modifier = Modifier.testTag(IndicatorTag),
                color = Color.Blue,
                trackColor = Color.Red,
            )
        }

        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        container.assertCenterColor(Color.Red)

        rule.mainClock.advanceTimeBy(300)
        rule.runOnIdle { progress.floatValue = 1f }
        rule.mainClock.advanceTimeBy(3000)

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
        container.assertCenterColor(Color.Blue)
    }

    @Test
    fun wavyDeterminate_defaultSize() {
        val indicator = setContentInContainer {
            LinearWavyProgressIndicator(progress = { 0f })
        }

        indicator
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultWavyHeight)
    }

    @Test
    fun wavyDeterminate_strokeWidthDoesNotChangeHeight() {
        val indicator = setContentInContainer {
            LinearWavyProgressIndicator(progress = { 0f }, strokeWidth = 10.dp)
        }

        indicator.assertHeightIsEqualTo(ExpectedDefaultWavyHeight)
    }

    @Test
    fun wavyDeterminate_color() {
        setContentInContainer { LinearWavyProgressIndicator(progress = { 1f }, color = Color.Blue) }
            .assertCenterColor(Color.Blue)
    }

    @Test
    fun wavyDeterminate_trackColor() {
        setContentInContainer {
                LinearWavyProgressIndicator(progress = { 0f }, trackColor = Color.Red)
            }
            .assertCenterColor(Color.Red)
    }

    @Test
    fun wavyDeterminate_defaultTrackColor_followsContentColor() {
        val container = setContentInContainer {
            Box(Modifier.contentColorProvider(Color.Black)) {
                LinearWavyProgressIndicator(progress = { 0f })
            }
        }

        container.assertCenterColor(calculateLowEmphasisContentColor(Color.Black))
    }

    @Test
    fun wavyDeterminate_recomposition_strokeWidth() {
        var strokeWidth by mutableStateOf(6.dp)
        val indicator = setContentInContainer {
            LinearWavyProgressIndicator(progress = { 0f }, strokeWidth = strokeWidth)
        }

        val initialImage = indicator.captureToImage()
        indicator
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultWavyHeight)

        rule.runOnIdle { strokeWidth = 12.dp }

        val updatedImage = indicator.captureToImage()
        indicator
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultWavyHeight)
        assertThat(updatedImage.toIntArray()).isNotEqualTo(initialImage.toIntArray())
    }

    @Test
    fun wavyDeterminate_recomposition_wavelength() {
        rule.mainClock.autoAdvance = false
        var wavelength by mutableStateOf(40.dp)
        rule.setGlimmerThemeContent {
            Box(Modifier.wrapContentSize(unbounded = true)) {
                Column {
                    Box(Modifier.testTag(ControlContainerTag)) {
                        LinearWavyProgressIndicator(progress = { 0.5f }, wavelength = 40.dp)
                    }
                    Box(Modifier.testTag(ContainerTag)) {
                        LinearWavyProgressIndicator(progress = { 0.5f }, wavelength = wavelength)
                    }
                }
            }
        }

        rule.mainClock.advanceTimeByFrame()
        assertThat(rule.onNodeWithTag(ContainerTag).captureToImage().toIntArray())
            .isEqualTo(rule.onNodeWithTag(ControlContainerTag).captureToImage().toIntArray())

        rule.runOnIdle { wavelength = 80.dp }
        rule.mainClock.advanceTimeByFrame()

        val indicator = rule.onNodeWithTag(ContainerTag)
        indicator
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultWavyHeight)
        assertThat(indicator.captureToImage().toIntArray())
            .isNotEqualTo(rule.onNodeWithTag(ControlContainerTag).captureToImage().toIntArray())
    }

    @Test
    fun wavyDeterminate_rtl_fillsFromRightEdge() {
        rule.mainClock.autoAdvance = false
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(Modifier.wrapContentSize(unbounded = true)) {
                    Box(Modifier.testTag(ContainerTag)) {
                        LinearWavyProgressIndicator(
                            progress = { 0.25f },
                            color = Color.Red,
                            trackColor = Color.Blue,
                        )
                    }
                }
            }
        }

        rule.mainClock.advanceTimeByFrame()
        val pixels = rule.onNodeWithTag(ContainerTag).captureToImage().toPixelMap()
        val centerY = pixels.height / 2
        assertThat(pixels.width).isEqualTo(360)
        assertThat(pixels[40, centerY]).isEqualTo(Color.Blue)
        assertThat(pixels[96, centerY]).isEqualTo(Color.Blue)
        assertThat(pixels[264, centerY]).isEqualTo(Color.Black)
        assertThat((0 until pixels.height).any { y -> pixels[320, y] == Color.Red }).isTrue()
        assertThat((0 until pixels.height).none { y -> pixels[320, y] == Color.Blue }).isTrue()
    }

    @Test
    fun wavyDeterminate_layoutDirectionSwitch_updatesDrawingDirection() {
        rule.mainClock.autoAdvance = false
        var layoutDirection by mutableStateOf(LayoutDirection.Ltr)
        rule.setGlimmerThemeContent(density = Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Box(Modifier.wrapContentSize(unbounded = true)) {
                    Box(Modifier.testTag(ContainerTag)) {
                        // 0.1f keeps amplitude 0 so waveOffset does not trigger redraws.
                        LinearWavyProgressIndicator(
                            progress = { 0.1f },
                            color = Color.Red,
                            trackColor = Color.Blue,
                        )
                    }
                }
            }
        }

        rule.mainClock.advanceTimeByFrame()
        val ltrPixels = rule.onNodeWithTag(ContainerTag).captureToImage().toPixelMap()
        assertThat(ltrPixels[20, ltrPixels.height / 2]).isEqualTo(Color.Red)
        assertThat(ltrPixels[ltrPixels.width - 20, ltrPixels.height / 2]).isEqualTo(Color.Blue)

        rule.runOnIdle { layoutDirection = LayoutDirection.Rtl }
        rule.mainClock.advanceTimeByFrame()
        val rtlPixels = rule.onNodeWithTag(ContainerTag).captureToImage().toPixelMap()
        assertThat(rtlPixels[20, rtlPixels.height / 2]).isEqualTo(Color.Blue)
        assertThat(rtlPixels[rtlPixels.width - 20, rtlPixels.height / 2]).isEqualTo(Color.Red)
    }

    @Test
    fun wavyIndeterminate_progress() {
        rule.setGlimmerThemeContent {
            LinearWavyProgressIndicator(modifier = Modifier.testTag(IndicatorTag))
        }

        rule.onNodeWithTag(IndicatorTag).assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
    }

    @Test
    fun wavyIndeterminate_defaultSize() {
        val indicator = setContentInContainer { LinearWavyProgressIndicator() }

        indicator
            .assertWidthIsEqualTo(ExpectedDefaultWidth)
            .assertHeightIsEqualTo(ExpectedDefaultWavyHeight)
    }

    @Test
    fun wavyIndeterminate_defaultTrackColor_followsContentColor() {
        rule.mainClock.autoAdvance = false
        val container = setContentInContainer {
            Box(Modifier.contentColorProvider(Color.Black)) { LinearWavyProgressIndicator() }
        }

        rule.mainClock.advanceTimeByFrame()

        container.assertCenterColor(calculateLowEmphasisContentColor(Color.Black))
    }

    /** Asserts that the pixel at the center of this node is [expected]. */
    private fun SemanticsNodeInteraction.assertCenterColor(expected: Color) {
        val centerColor = captureToImage().toPixelMap().run { get(width / 2, height / 2) }
        assertThat(centerColor).isEqualTo(expected)
    }

    /**
     * Sets [content] without a maximum size, so the screen size can't shrink the indicator, and
     * returns the box around it. Size and color assertions use this box, because the indicator's
     * own semantics bounds are taller than its layout to meet TalkBack's minimum focus size.
     */
    private fun setContentInContainer(content: @Composable () -> Unit): SemanticsNodeInteraction {
        rule.setGlimmerThemeContent {
            Box(Modifier.wrapContentSize(unbounded = true)) {
                Box(Modifier.testTag(ContainerTag)) { content() }
            }
        }
        return rule.onNodeWithTag(ContainerTag)
    }
}

private const val IndicatorTag = "indicator"

private const val ContainerTag = "container"

private const val ControlContainerTag = "control_container"

private val ExpectedDefaultWidth = 360.dp

private val ExpectedDefaultHeight = 6.dp

private val ExpectedDefaultWavyHeight = 12.dp
