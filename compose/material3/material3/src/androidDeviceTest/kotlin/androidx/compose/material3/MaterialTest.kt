/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.compose.material3

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.testutils.assertShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalCursorBlinkEnabled
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getAlignmentLinePosition
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.math.max
import kotlin.math.min

/**
 * Wraps Compose content in a [MaterialTheme] and a [Surface].
 *
 * @param colorScheme a [ColorScheme] to provide to the theme. Usually a [lightColorScheme],
 *   [darkColorScheme], or a dynamic one
 * @param modifier a [Modifier] to be applied at the [Surface] wrapper
 */
fun ComposeContentTestRule.setMaterialContent(
    colorScheme: ColorScheme,
    modifier: Modifier = Modifier,
    composable: @Composable () -> Unit,
) {
    setContent {
        MaterialTheme(colorScheme = colorScheme) {
            // Set any cursor in the content to never blink. This should ensure it does not trigger
            // UI test flakes.
            CompositionLocalProvider(LocalCursorBlinkEnabled provides false) {
                Surface(modifier = modifier) {
                    val windowInfo = LocalWindowInfo.current
                    val focusedWindowInfo =
                        remember(windowInfo) {
                            object : WindowInfo by windowInfo {
                                override val isWindowFocused = true
                            }
                        }
                    CompositionLocalProvider(LocalWindowInfo provides focusedWindowInfo, composable)
                }
            }
        }
    }
}

fun <T> ComposeTestRule.runOnIdleWithDensity(action: Density.() -> T): T {
    return runOnIdle { density.action() }
}

fun SemanticsNodeInteraction.getFirstBaselinePosition() = getAlignmentLinePosition(FirstBaseline)

fun SemanticsNodeInteraction.getLastBaselinePosition() = getAlignmentLinePosition(LastBaseline)

fun SemanticsNodeInteraction.assertIsSquareWithSize(expectedSize: Dp, tolerance: Dp = 0.5.dp) =
    assertWidthIsEqualTo(expectedSize, tolerance).assertHeightIsEqualTo(expectedSize, tolerance)

fun ComposeTestRule.rootWidth(): Dp = onRoot().getUnclippedBoundsInRoot().width

fun ComposeTestRule.rootHeight(): Dp = onRoot().getUnclippedBoundsInRoot().height

/** Constant to emulate very big but finite constraints */
val BigTestMaxWidth = 5000.dp
val BigTestMaxHeight = 5000.dp

fun ComposeContentTestRule.setMaterialContentForSizeAssertions(
    parentMaxWidth: Dp = BigTestMaxWidth,
    parentMaxHeight: Dp = BigTestMaxHeight,
    // TODO : figure out better way to make it flexible
    content: @Composable () -> Unit,
): SemanticsNodeInteraction {
    setContent {
        MaterialTheme {
            // Set any cursor in the content to never blink. This should ensure it does not trigger
            // UI test flakes.
            CompositionLocalProvider(LocalCursorBlinkEnabled provides false) {
                Surface {
                    Box {
                        Box(
                            Modifier.sizeIn(maxWidth = parentMaxWidth, maxHeight = parentMaxHeight)
                                .testTag("containerForSizeAssertion")
                        ) {
                            content()
                        }
                    }
                }
            }
        }
    }

    return onNodeWithTag("containerForSizeAssertion")
}

@RequiresApi(Build.VERSION_CODES.O)
fun ComposeContentTestRule.assertContentShape(
    expectedShape: @Composable () -> Shape,
    expectedSize: @Composable () -> DpSize,
    expectedColor: @Composable () -> Color,
    interaction: SemanticsNodeInteraction.() -> Unit = {},
    matcher: SemanticsNodeInteractionsProvider.() -> SemanticsNodeInteraction = { onRoot() },
    content: @Composable () -> Unit,
) {
    var expectedShapeValue: Shape? = null
    var expectedSizeValue: Size? = null
    var expectedColorValue: Color? = null

    setContent {
        expectedColorValue = expectedColor()
        expectedShapeValue = expectedShape()
        expectedSizeValue = with(density) { expectedSize().toSize() }
        content()
    }

    matcher().interaction()
    matcher()
        .captureToImage()
        .assertShape(
            density = density,
            backgroundColor = null,
            shape = expectedShapeValue!!,
            shapeSize = expectedSizeValue!!,
            shapeColor = expectedColorValue!!,
        )
}

/**
 * Logic forked from
 * compose/material/material/src/commonMain/kotlin/androidx/compose/material/MaterialTextSelectionColors.kt
 *
 * Calculates the contrast ratio of [foreground] against [background], returning a value between 1
 * and 21. (1:1 and 21:1 ratios).
 *
 * Formula taken from
 * [WCAG 2.0](https://www.w3.org/TR/UNDERSTANDING-WCAG20/visual-audio-contrast-contrast.html#contrast-ratiodef)
 *
 * Note: [foreground] and [background] *must* be opaque. See [Color.compositeOver] to pre-composite
 * a translucent foreground over the background.
 *
 * @return the contrast ratio as a value between 1 and 21. See [calculateContrastRatio]
 */
fun calculateContrastRatio(foreground: Color, background: Color): Float {
    val foregroundLuminance = foreground.luminance() + 0.05f
    val backgroundLuminance = background.luminance() + 0.05f
    return max(foregroundLuminance, backgroundLuminance) /
        min(foregroundLuminance, backgroundLuminance)
}
