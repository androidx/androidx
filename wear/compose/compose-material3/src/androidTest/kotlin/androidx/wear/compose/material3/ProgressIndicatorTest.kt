/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.wear.compose.material3

import android.os.Build
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

class CircularProgressIndicatorTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun supports_testtag() {
        setContentWithTheme {
            CircularProgressIndicator(progress = { 0.5f }, modifier = Modifier.testTag(TEST_TAG))
        }

        rule.onNodeWithTag(TEST_TAG).assertExists()
    }

    @Test
    fun allows_semantics_to_be_added_correctly() {
        val progress = mutableStateOf(0f)
        setContentWithTheme {
            CircularProgressIndicator(
                modifier =
                    Modifier.testTag(TEST_TAG).semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(progress.value, 0f..1f)
                    },
                progress = { progress.value },
            )
        }
        rule.onNodeWithTag(TEST_TAG).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))

        rule.runOnIdle { progress.value = 0.5f }

        rule.onNodeWithTag(TEST_TAG).assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun contains_progress_color() {
        setContentWithTheme {
            CircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = { 1f },
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        // With default stroke width the filled progress approximately takes 16% of the control.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 15f..18f)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Red)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun contains_progress_incomplete_color() {
        setContentWithTheme {
            CircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = { 0f },
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Yellow)
        // With default stroke width the progress track approximately takes 16% of the control.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 15f..18f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun change_start_end_angle() {
        setContentWithTheme {
            CircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = { 0.5f },
                startAngle = 0f,
                endAngle = 180f,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        // Color should take approximately a quarter of the full screen color percentages,
        // eg 16% / 4 ≈ 4%.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 3f..5f)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 3f..5f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun set_small_stroke_width() {
        setContentWithTheme {
            CircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = { 0.5f },
                strokeWidth = CircularProgressIndicatorDefaults.smallStrokeWidth,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 5f..7f)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 5f..7f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun set_large_stroke_width() {
        setContentWithTheme {
            CircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = { 0.5f },
                strokeWidth = CircularProgressIndicatorDefaults.largeStrokeWidth,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        // Because of the stroke cap, progress color takes same amount as track color.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 8f..10f)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 8f..10f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun progress_disabled_contains_disabled_colors() {
        setContentWithTheme {
            CircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = { 0.5f },
                enabled = false,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                        disabledIndicatorColor = Color.Blue,
                        disabledTrackColor = Color.Green,
                    ),
            )
        }

        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Yellow)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Red)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(Color.Blue)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(Color.Green)
    }

    @Test
    fun indeterminate_animation_does_not_recompose_circular_progress_indicator() {
        rule.withCompositionTrace { recorder ->
            rule.mainClock.autoAdvance = false
            setContentWithTheme {
                CircularProgressIndicator(modifier = Modifier.size(COMPONENT_SIZE))
            }
            rule.advanceFramesAndWaitForIdle(frameCount = 1)
            assertThat(recorder.eventsInMaterial3File("CircularProgressIndicator.kt")).isNotEmpty()
            recorder.reset()

            // Advance past the 1250ms hold in circularIndeterminateRotationAnimationSpec so
            // globalRotation, additionalRotation, and progressAnimation are all animating.
            rule.mainClock.advanceTimeBy(1250L)
            rule.advanceFramesAndWaitForIdle(frameCount = 30)

            assertThat(recorder.eventsInMaterial3File("CircularProgressIndicator.kt")).isEmpty()
        }
    }

    @Test
    fun determinate_progress_animation_does_not_recompose_circular_progress_indicator() {
        val progress = mutableFloatStateOf(0.2f)
        rule.withCompositionTrace { recorder ->
            setContentWithTheme {
                CircularProgressIndicator(
                    progress = { progress.floatValue },
                    modifier = Modifier.size(COMPONENT_SIZE),
                )
            }
            assertThat(recorder.eventsInMaterial3File("CircularProgressIndicator.kt")).isNotEmpty()
            rule.mainClock.autoAdvance = false

            // Flush any initial target-update recomposition (remember reads progress() on first
            // composition) and step through the animation.
            rule.runOnIdle { progress.floatValue = 0.8f }
            rule.advanceFramesAndWaitForIdle(frameCount = 1)
            recorder.reset()
            rule.advanceFramesAndWaitForIdle(frameCount = 30)

            assertThat(recorder.eventsInMaterial3File("CircularProgressIndicator.kt")).isEmpty()
        }
    }

    @Test
    fun determinate_overflow_progress_animation_does_not_recompose_circular_progress_indicator() {
        val progress = mutableFloatStateOf(0.2f)
        rule.withCompositionTrace { recorder ->
            setContentWithTheme {
                CircularProgressIndicator(
                    progress = { progress.floatValue },
                    allowProgressOverflow = true,
                    modifier = Modifier.size(COMPONENT_SIZE),
                )
            }
            assertThat(recorder.eventsInMaterial3File("CircularProgressIndicator.kt")).isNotEmpty()
            rule.mainClock.autoAdvance = false

            // Delta > 1f exercises the 3-phase createOverflowProgressAnimationSpec (~1117ms) and
            // animatedOverflowColor. Flush any target-update frame (updatedProgress() is read
            // directly in composition today) and step through the animation.
            rule.runOnIdle { progress.floatValue = 1.5f }
            rule.advanceFramesAndWaitForIdle(frameCount = 1)
            recorder.reset()
            rule.advanceFramesAndWaitForIdle(frameCount = 75)

            assertThat(recorder.eventsInMaterial3File("CircularProgressIndicator.kt")).isEmpty()
        }
    }

    private fun setContentWithTheme(composable: @Composable BoxScope.() -> Unit) {
        // Use constant size modifier to limit relative color percentage ranges.
        rule.setContentWithTheme(modifier = Modifier.size(COMPONENT_SIZE)) {
            ScreenConfiguration(SCREEN_SIZE_LARGE) { composable() }
        }
    }
}

class DrawCircularProgressIndicatorTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun supports_testtag() {
        setContentWithTheme {
            DrawCircularProgressIndicator(progress = 0.5f, modifier = Modifier.testTag(TEST_TAG))
        }

        rule.onNodeWithTag(TEST_TAG).assertExists()
    }

    @Test
    fun allows_semantics_to_be_added_correctly() {
        val progress = mutableStateOf(0f)
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier =
                    Modifier.testTag(TEST_TAG).semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(progress.value, 0f..1f)
                    },
                progress = progress.value,
            )
        }
        rule.onNodeWithTag(TEST_TAG).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))

        rule.runOnIdle { progress.value = 0.5f }

        rule.onNodeWithTag(TEST_TAG).assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f))
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun contains_progress_color() {
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = 1f,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        // With default stroke width the filled progress approximately takes 16% of the control.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 15f..18f)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Red)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun contains_progress_incomplete_color() {
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = 0f,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Yellow)
        // With default stroke width the progress track approximately takes 16% of the control.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 15f..18f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun change_start_end_angle() {
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = 0.5f,
                startAngle = 0f,
                endAngle = 180f,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        // Color should take approximately a quarter of the full screen color percentages,
        // eg 16% / 4 ≈ 4%.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 3f..5f)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 3f..5f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun set_small_stroke_width() {
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = 0.5f,
                strokeWidth = CircularProgressIndicatorDefaults.smallStrokeWidth,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 5f..7f)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 5f..7f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun set_large_stroke_width() {
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = 0.5f,
                strokeWidth = CircularProgressIndicatorDefaults.largeStrokeWidth,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                    ),
            )
        }

        rule.waitForIdle()
        // Because of the stroke cap, progress color takes same amount as track color.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Yellow, 8f..10f)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertColorInPercentageRange(Color.Red, 8f..10f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun progress_disabled_contains_disabled_colors() {
        setContentWithTheme {
            DrawCircularProgressIndicator(
                modifier = Modifier.size(COMPONENT_SIZE).testTag(TEST_TAG),
                progress = 0.5f,
                enabled = false,
                colors =
                    ProgressIndicatorDefaults.colors(
                        indicatorColor = Color.Yellow,
                        trackColor = Color.Red,
                        disabledIndicatorColor = Color.Blue,
                        disabledTrackColor = Color.Green,
                    ),
            )
        }

        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Yellow)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(Color.Red)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(Color.Blue)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(Color.Green)
    }

    private fun setContentWithTheme(composable: @Composable BoxScope.() -> Unit) {
        // Use constant size modifier to limit relative color percentage ranges.
        rule.setContentWithTheme(modifier = Modifier.size(COMPONENT_SIZE)) {
            ScreenConfiguration(SCREEN_SIZE_LARGE) { composable() }
        }
    }
}

@Composable
internal fun DrawCircularProgressIndicator(
    progress: Float,
    modifier: Modifier = Modifier,
    allowProgressOverflow: Boolean = false,
    startAngle: Float = CircularProgressIndicatorDefaults.StartAngle,
    endAngle: Float = startAngle,
    colors: ProgressIndicatorColors = ProgressIndicatorDefaults.colors(),
    strokeWidth: Dp = CircularProgressIndicatorDefaults.largeStrokeWidth,
    gapSize: Dp = CircularProgressIndicatorDefaults.calculateRecommendedGapSize(strokeWidth),
    enabled: Boolean = true,
) {
    Spacer(
        modifier.fillMaxSize().focusable().drawWithCache {
            onDrawWithContent {
                drawCircularProgressIndicator(
                    progress = progress,
                    allowProgressOverflow = allowProgressOverflow,
                    startAngle = startAngle,
                    endAngle = endAngle,
                    strokeWidth = strokeWidth,
                    colors = colors,
                    gapSize = gapSize,
                    enabled = enabled,
                )
            }
        }
    )
}

private val COMPONENT_SIZE = 204.dp
