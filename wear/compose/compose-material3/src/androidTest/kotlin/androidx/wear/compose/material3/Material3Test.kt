/*
 * Copyright 2023 The Android Open Source Project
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

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.testutils.assertPixelColor
import androidx.compose.testutils.assertShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.toSize
import androidx.test.platform.app.InstrumentationRegistry
import androidx.wear.compose.foundation.LocalReduceMotion
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import org.junit.Assert
import org.junit.rules.TestName

/** Constant to emulate very big but finite constraints */
val BigTestMaxWidth = 5000.dp
val BigTestMaxHeight = 5000.dp

/** Screen size constants for screenshot tests */
val SCREEN_SIZE_SMALL = 192
val SCREEN_SIZE_LARGE = 228

enum class ScreenSize(val size: Int) {
    SMALL(SCREEN_SIZE_SMALL),
    LARGE(SCREEN_SIZE_LARGE),
}

enum class ScreenShape(val isRound: Boolean) {
    ROUND_DEVICE(true)
}

/**
 * Provides a composable function that allows you to place your content in different screen
 * configurations within your UI tests. This is useful for testing how your composables behave on
 * different screen sizes and form factors (e.g. round or square screens).
 *
 * @param desiredScreenSizeDp The desired screen size in dp. The composable will be placed into a
 *   square box with this side length. The final screen size is limited to the actual size of the
 *   test device.
 * @param isRound An optional boolean value to specify if the simulated screen should be round. If
 *   `true`, the screen is considered round. If `false`, it is considered rectangular. If `null`,
 *   the original device's roundness setting is used.
 * @param content The composable content to be tested within the modified screen configuration.
 */
@SuppressLint("LocalContextConfigurationRead")
@Composable
fun ScreenConfiguration(
    desiredScreenSizeDp: Int,
    isRound: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val originalConfiguration = LocalConfiguration.current
    val originalContext = LocalContext.current

    val fixedScreenSizeConfiguration =
        remember(originalConfiguration) {
            Configuration(originalConfiguration).apply {
                screenWidthDp = min(desiredScreenSizeDp, originalConfiguration.screenWidthDp)
                screenHeightDp = min(desiredScreenSizeDp, originalConfiguration.screenHeightDp)
                if (isRound != null) {
                    screenLayout =
                        if (isRound) Configuration.SCREENLAYOUT_ROUND_YES
                        else Configuration.SCREENLAYOUT_ROUND_NO
                }
            }
        }

    originalContext.resources.configuration.updateFrom(fixedScreenSizeConfiguration)
    DisposableEffect(Unit) {
        onDispose { originalContext.resources.configuration.updateFrom(originalConfiguration) }
    }

    CompositionLocalProvider(
        LocalContext provides originalContext,
        LocalConfiguration provides fixedScreenSizeConfiguration,
    ) {
        Box(
            modifier =
                Modifier.size(desiredScreenSizeDp.dp)
                    .background(MaterialTheme.colorScheme.background)
        ) {
            content()
        }
    }
}

/**
 * Valid characters for golden identifiers are [A-Za-z0-9_-] TestParameterInjector adds '[' +
 * parameter_values + ']' + ',' to the test name.
 */
fun TestName.goldenIdentifier(): String =
    methodName.replace("[", "_").replace("]", "").replace(",", "_")

internal const val TEST_TAG = "test-item"

@Composable
fun TestImage(iconLabel: String = "TestIcon") {
    val testImage = Icons.Outlined.Add
    Image(
        testImage,
        iconLabel,
        modifier = Modifier.fillMaxSize().testTag(iconLabel),
        contentScale = ContentScale.Fit,
        alignment = Alignment.Center,
    )
}

@Composable
fun TestIcon(modifier: Modifier = Modifier, iconLabel: String = "TestIcon") {
    val testImage = Icons.Outlined.Add
    Icon(
        imageVector = testImage,
        contentDescription = iconLabel,
        modifier = modifier.testTag(iconLabel),
    )
}

@Composable
fun CenteredText(text: String) {
    Column(verticalArrangement = Arrangement.Center) { Text(text) }
}

fun ComposeContentTestRule.setContentWithThemeForSizeAssertions(
    parentMaxWidth: Dp = BigTestMaxWidth,
    parentMaxHeight: Dp = BigTestMaxHeight,
    useUnmergedTree: Boolean = false,
    content: @Composable () -> Unit,
): SemanticsNodeInteraction {
    setContent {
        MaterialTheme {
            Box(
                Modifier.sizeIn(maxWidth = parentMaxWidth, maxHeight = parentMaxHeight)
                    .testTag("containerForSizeAssertion")
            ) {
                content()
            }
        }
    }

    return onNodeWithTag("containerForSizeAssertion", useUnmergedTree)
}

fun ComposeContentTestRule.textStyleOf(text: String): TextStyle {
    val textLayoutResults = mutableListOf<TextLayoutResult>()
    onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(
        SemanticsActions.GetTextLayoutResult
    ) {
        val _ = it(textLayoutResults)
    }
    return textLayoutResults[0].layoutInput.style
}

fun ComposeContentTestRule.setContentWithTheme(
    modifier: Modifier = Modifier,
    composable: @Composable BoxScope.() -> Unit,
) {
    setContent { MaterialTheme { Box(modifier = modifier, content = composable) } }
}

internal fun ComposeContentTestRule.dialogOnBackPressedDispatcher(
    tag: String = TEST_TAG
): OnBackPressedDispatcher {
    val view = onNodeWithTag(tag).fetchSemanticsNode().root as View
    return view.findViewTreeOnBackPressedDispatcherOwner()!!.onBackPressedDispatcher
}

internal fun ComposeContentTestRule.swipeToDismiss(tag: String = TEST_TAG) {
    if (Build.VERSION.SDK_INT > Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        val dispatcher = dialogOnBackPressedDispatcher(tag)
        runOnIdle {
            dispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1f, 0.1f, 0.1f, BackEventCompat.EDGE_LEFT)
            )
            dispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1f, 0.1f, 0.8f, BackEventCompat.EDGE_LEFT)
            )
            dispatcher.onBackPressed()
        }
    } else {
        onNodeWithTag(tag).performTouchInput { swipeRight() }
    }
}

internal fun ComposeContentTestRule.verifyTapSize(
    expectedSize: Dp,
    content: @Composable (modifier: Modifier) -> Unit,
) {
    setContentWithTheme { content(Modifier.testTag(TEST_TAG)) }
    waitForIdle()

    onNodeWithTag(TEST_TAG)
        .assertTouchHeightIsEqualTo(expectedSize)
        .assertTouchWidthIsEqualTo(expectedSize)
}

internal fun ComposeContentTestRule.verifyActualSize(
    expectedSize: Dp,
    content: @Composable (modifier: Modifier) -> Unit,
) {
    setContentWithTheme { content(Modifier.testTag(TEST_TAG)) }
    waitForIdle()

    onNodeWithTag(TEST_TAG).assertHeightIsEqualTo(expectedSize).assertWidthIsEqualTo(expectedSize)
}

@RequiresApi(Build.VERSION_CODES.O)
internal fun ComposeContentTestRule.verifyColors(
    status: Status,
    expectedContainerColor: @Composable () -> Color,
    expectedContentColor: @Composable () -> Color,
    applyAlphaForDisabled: Boolean = true,
    content: @Composable () -> Color,
) {
    val testBackgroundColor = Color.White
    var finalExpectedContainerColor = Color.Transparent
    var finalExpectedContent = Color.Transparent
    var actualContentColor = Color.Transparent
    setContentWithTheme {
        finalExpectedContainerColor =
            if (status.enabled() || !applyAlphaForDisabled) {
                    expectedContainerColor()
                } else {
                    expectedContainerColor().copy(DisabledContentAlpha)
                }
                .compositeOver(testBackgroundColor)
        finalExpectedContent =
            if (status.enabled() || !applyAlphaForDisabled) {
                expectedContentColor()
            } else {
                expectedContentColor().copy(DisabledContentAlpha)
            }
        Box(Modifier.fillMaxSize().background(testBackgroundColor)) {
            actualContentColor = content()
        }
    }
    Assert.assertEquals(finalExpectedContent, actualContentColor)
    onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(finalExpectedContainerColor)
}

@RequiresApi(Build.VERSION_CODES.O)
internal fun ComposeContentTestRule.verifyFocusRingDrawnAfterFocusInteraction(
    content: @Composable (modifier: Modifier, interactionSource: MutableInteractionSource) -> Unit
) {
    val interactionSource = MutableInteractionSource()
    setContentWithFocusRing { content(Modifier.testTag(TEST_TAG), interactionSource) }

    runOnIdle { interactionSource.tryEmit(FocusInteraction.Focus()) }

    assertFocusRingDrawn(onNodeWithTag(TEST_TAG))
}

@RequiresApi(Build.VERSION_CODES.O)
internal fun ComposeContentTestRule.verifyFocusRingDrawnAfterRequestFocus(
    focusTarget: SemanticsMatcher,
    content: @Composable (modifier: Modifier) -> Unit,
) {
    lateinit var inputModeManager: InputModeManager
    setContentWithFocusRing {
        inputModeManager = LocalInputModeManager.current
        content(Modifier.testTag(TEST_TAG))
    }

    runOnIdle { inputModeManager.requestInputMode(InputMode.Keyboard) }
    val nodes = onAllNodes(focusTarget)
    val count = nodes.fetchSemanticsNodes().size
    for (i in 0 until count) {
        nodes[i].requestFocus()
        assertFocusRingDrawn(onNode(isFocused()))
    }
}

private fun ComposeContentTestRule.setContentWithFocusRing(content: @Composable () -> Unit) {
    setContentWithTheme {
        CompositionLocalProvider(
            LocalRippleThemeConfiguration provides RippleDefaults.InsetFocusRingThemeConfiguration,
            LocalRippleConfiguration provides
                RippleConfiguration(
                    focus =
                        RippleConfiguration.Focus.InsetRing(
                            outerStrokeColor = FocusRingOuterTestColor,
                            innerStrokeColor = FocusRingInnerTestColor,
                        )
                ),
            content = content,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private fun ComposeContentTestRule.assertFocusRingDrawn(node: SemanticsNodeInteraction) {
    val pixelMap = node.captureToImage().toPixelMap()
    val outerStrokeOffsetPx = with(density) { FocusRingOuterStrokeSampleOffset.roundToPx() }
    val innerStrokeOffsetPx = with(density) { FocusRingInnerStrokeSampleOffset.roundToPx() }
    val centerX = pixelMap.width / 2
    val centerY = pixelMap.height / 2

    fun Color.isCloseTo(expected: Color): Boolean =
        abs(red - expected.red) < 0.02f &&
            abs(green - expected.green) < 0.02f &&
            abs(blue - expected.blue) < 0.02f &&
            abs(alpha - expected.alpha) < 0.02f

    // Find the outer edge on each side (left, right, top, bottom) along the center lines by
    // walking inward from the bitmap boundary until the first solid FocusRingOuterTestColor pixel
    // (skipping any anti-aliased outer fringe pixels on curved or sloped edges) and stepping back
    // 1px when the preceding pixel is an anti-aliased fringe pixel so that outerStrokeOffsetPx and
    // innerStrokeOffsetPx are measured from the outer boundary rather than inside the stroke.
    fun findOuterBoundary(indices: IntProgression, pixelAt: (Int) -> Color): Int {
        val outsideColor = pixelAt(indices.first)
        val firstSolid = indices.first { pixelAt(it).isCloseTo(FocusRingOuterTestColor) }
        val prev = firstSolid - indices.step
        return if (firstSolid != indices.first && !pixelAt(prev).isCloseTo(outsideColor)) {
            prev
        } else {
            firstSolid
        }
    }
    val leftEdgePx = findOuterBoundary(0..centerX) { pixelMap[it, centerY] }
    val rightEdgePx = findOuterBoundary(pixelMap.width - 1 downTo centerX) { pixelMap[it, centerY] }
    val topEdgePx = findOuterBoundary(0..centerY) { pixelMap[centerX, it] }
    val bottomEdgePx =
        findOuterBoundary(pixelMap.height - 1 downTo centerY) { pixelMap[centerX, it] }

    // On sloped or curved edges (such as EdgeButton), the horizontal/diagonal cross section of the
    // outer stroke is wider than its perpendicular dp width, and BorderRenderer's ceil() rounding
    // and anti-aliasing can shift the outer/inner boundary by up to 3px (or 1 diagonal step on 45°
    // corners at low densities). Check around the nominal sample point along the inward direction.
    fun assertInnerStrokeColor(x: Int, y: Int, stepX: Int, stepY: Int) {
        val matchStep =
            (-1..3).firstOrNull { step ->
                val sx = x + step * stepX
                val sy = y + step * stepY
                sx in 0 until pixelMap.width &&
                    sy in 0 until pixelMap.height &&
                    pixelMap[sx, sy].isCloseTo(FocusRingInnerTestColor)
            } ?: 0
        pixelMap.assertPixelColor(
            expected = FocusRingInnerTestColor,
            x = x + matchStep * stepX,
            y = y + matchStep * stepY,
        )
    }

    // For each edge (left, right, top, bottom), take a middle point and make sure that both the
    // outer stroke and inner stroke have their expected focus ring colors.
    pixelMap.assertPixelColor(FocusRingOuterTestColor, leftEdgePx + outerStrokeOffsetPx, centerY)
    pixelMap.assertPixelColor(FocusRingOuterTestColor, rightEdgePx - outerStrokeOffsetPx, centerY)
    pixelMap.assertPixelColor(FocusRingOuterTestColor, centerX, topEdgePx + outerStrokeOffsetPx)
    pixelMap.assertPixelColor(FocusRingOuterTestColor, centerX, bottomEdgePx - outerStrokeOffsetPx)
    assertInnerStrokeColor(x = leftEdgePx + innerStrokeOffsetPx, y = centerY, stepX = 1, stepY = 0)
    assertInnerStrokeColor(
        x = rightEdgePx - innerStrokeOffsetPx,
        y = centerY,
        stepX = -1,
        stepY = 0,
    )
    assertInnerStrokeColor(x = centerX, y = topEdgePx + innerStrokeOffsetPx, stepX = 0, stepY = 1)
    assertInnerStrokeColor(
        x = centerX,
        y = bottomEdgePx - innerStrokeOffsetPx,
        stepX = 0,
        stepY = -1,
    )

    // Find the component's tight visual bounding box [minX..maxX, topEdgePx..bottomEdgePx]
    // (for tapered shapes like EdgeButton, the widest X near the top is wider than leftEdgePx at
    // centerY). For rounded or curved components (including EdgeButton which hugs the curvature of
    // the screen), the 4 corners of this bounding box lie outside the component: walk inward from
    // each of the 4 bounding-box corners along the 45° diagonal until the first solid
    // FocusRingOuterTestColor pixel and step back 1px to the outer boundary (or 0 for sharp 0.dp
    // corners such as RectangleShape, where the corner pixel itself is already the outer stroke
    // color).
    // Sampling both the outer stroke and the inner stroke along the corner diagonal verifies two
    // things:
    // 1. The component's container color does not spill outside the focus ring at the corner
    //    (which would happen if the focus ring's corner radius were larger than the component's).
    // 2. Both the outer and inner focus ring strokes follow the component's corner curvature and
    //    are drawn to their full thickness around the corner rather than being clipped thin or cut
    //    off.
    fun findHorizontalBound(indices: IntProgression): Int {
        val firstSolidX = indices.first { x ->
            (topEdgePx..bottomEdgePx).any { y ->
                pixelMap[x, y].isCloseTo(FocusRingOuterTestColor)
            }
        }
        val prevX = firstSolidX - indices.step
        val hasAntiAliasedFringe =
            firstSolidX != indices.first &&
                (topEdgePx..bottomEdgePx).any { y ->
                    pixelMap[firstSolidX, y].isCloseTo(FocusRingOuterTestColor) &&
                        !pixelMap[prevX, y].isCloseTo(pixelMap[indices.first, y])
                }
        return if (hasAntiAliasedFringe) prevX else firstSolidX
    }
    val minX = findHorizontalBound(0..centerX)
    val maxX = findHorizontalBound(pixelMap.width - 1 downTo centerX)
    val diagonalLimit =
        minOf(centerX - minX, maxX - centerX, centerY - topEdgePx, bottomEdgePx - centerY)
    fun findCornerStartOffset(startX: Int, startY: Int, stepX: Int, stepY: Int): Int {
        fun pixelAt(step: Int) = pixelMap[startX + step * stepX, startY + step * stepY]
        val firstSolid = (0..diagonalLimit).first { pixelAt(it).isCloseTo(FocusRingOuterTestColor) }
        if (firstSolid == 0) {
            return 0
        }
        val outsideColor = pixelAt(0)
        val firstNonOutside = (0..firstSolid).first { !pixelAt(it).isCloseTo(outsideColor) }
        Assert.assertTrue(
            "Unexpected non-background pixels before focus ring along corner diagonal from " +
                "($startX, $startY): firstNonOutside=$firstNonOutside, firstOuterRing=$firstSolid",
            firstSolid - firstNonOutside <= 3,
        )
        return firstSolid - 1
    }
    val topLeftCornerStartPx = findCornerStartOffset(minX, topEdgePx, 1, 1)
    val bottomLeftCornerStartPx = findCornerStartOffset(minX, bottomEdgePx, 1, -1)
    val topRightCornerStartPx = findCornerStartOffset(maxX, topEdgePx, -1, 1)
    val bottomRightCornerStartPx = findCornerStartOffset(maxX, bottomEdgePx, -1, -1)
    // Project the radial stroke sample offsets onto the 45° diagonal (dx = dy = r / sqrt(2)).
    val cornerOuterOffsetPx =
        with(density) { (FocusRingOuterStrokeSampleOffset / sqrt(2f)).roundToPx() }
    val cornerInnerOffsetPx =
        with(density) { (FocusRingInnerStrokeSampleOffset / sqrt(2f)).roundToPx() }
    val topLeftOuterOffset = topLeftCornerStartPx + cornerOuterOffsetPx
    val topLeftInnerOffset = topLeftCornerStartPx + cornerInnerOffsetPx
    val bottomLeftOuterOffset = bottomLeftCornerStartPx + cornerOuterOffsetPx
    val bottomLeftInnerOffset = bottomLeftCornerStartPx + cornerInnerOffsetPx
    val topRightOuterOffset = topRightCornerStartPx + cornerOuterOffsetPx
    val topRightInnerOffset = topRightCornerStartPx + cornerInnerOffsetPx
    val bottomRightOuterOffset = bottomRightCornerStartPx + cornerOuterOffsetPx
    val bottomRightInnerOffset = bottomRightCornerStartPx + cornerInnerOffsetPx
    pixelMap.assertPixelColor(
        FocusRingOuterTestColor,
        minX + topLeftOuterOffset,
        topEdgePx + topLeftOuterOffset,
    )
    pixelMap.assertPixelColor(
        FocusRingOuterTestColor,
        minX + bottomLeftOuterOffset,
        bottomEdgePx - bottomLeftOuterOffset,
    )
    pixelMap.assertPixelColor(
        FocusRingOuterTestColor,
        maxX - topRightOuterOffset,
        topEdgePx + topRightOuterOffset,
    )
    pixelMap.assertPixelColor(
        FocusRingOuterTestColor,
        maxX - bottomRightOuterOffset,
        bottomEdgePx - bottomRightOuterOffset,
    )
    assertInnerStrokeColor(
        x = minX + topLeftInnerOffset,
        y = topEdgePx + topLeftInnerOffset,
        stepX = 1,
        stepY = 1,
    )
    assertInnerStrokeColor(
        x = minX + bottomLeftInnerOffset,
        y = bottomEdgePx - bottomLeftInnerOffset,
        stepX = 1,
        stepY = -1,
    )
    assertInnerStrokeColor(
        x = maxX - topRightInnerOffset,
        y = topEdgePx + topRightInnerOffset,
        stepX = -1,
        stepY = 1,
    )
    assertInnerStrokeColor(
        x = maxX - bottomRightInnerOffset,
        y = bottomEdgePx - bottomRightInnerOffset,
        stepX = -1,
        stepY = -1,
    )
}

private val FocusRingOuterTestColor = Color.Magenta
private val FocusRingInnerTestColor = Color.Green
private val DefaultInsetRing =
    RippleDefaults.InsetFocusRingThemeConfiguration.focus
        as RippleThemeConfiguration.Focus.InsetRing
private val FocusRingOuterStrokeSampleOffset = DefaultInsetRing.outerStrokeWidth / 2
private val FocusRingInnerStrokeSampleOffset =
    (DefaultInsetRing.outerStrokeWidth + DefaultInsetRing.innerStrokeWidth) / 2

/** Checks that [expectedColor] is in the percentage [range] of an [ImageBitmap] color histogram */
fun ImageBitmap.assertColorInPercentageRange(
    expectedColor: Color,
    range: ClosedFloatingPointRange<Float> = 50.0f..100.0f,
) {
    val histogram = histogram()
    if (!histogram.containsKey(expectedColor)) {
        throw AssertionError("Expected color $expectedColor was not found in the bitmap.")
    }

    val actualPercent =
        ((histogram[expectedColor]!! * 100.0) / (width.toLong() * height.toLong())).toFloat()
    if (actualPercent !in range) {
        throw AssertionError(
            "Expected color $expectedColor found " +
                "$actualPercent%, not in the percentage range $range"
        )
    }
}

/**
 * Asserts that the layout of this node has height equal to [expectedHeight].
 *
 * @throws AssertionError if comparison fails.
 */
internal fun SemanticsNodeInteraction.assertHeightIsEqualTo(
    expectedHeight: Dp,
    tolerance: Dp = Dp(0.5f),
): SemanticsNodeInteraction {
    return withUnclippedBoundsInRoot {
        it.height.assertIsEqualTo(expectedHeight, "height", tolerance)
    }
}

private fun SemanticsNodeInteraction.withUnclippedBoundsInRoot(
    assertion: (DpRect) -> Unit
): SemanticsNodeInteraction {
    val node = fetchSemanticsNode("Failed to retrieve bounds of the node.")
    val bounds =
        with(node.root!!.density) {
            node.unclippedBoundsInRoot.let {
                DpRect(it.left.toDp(), it.top.toDp(), it.right.toDp(), it.bottom.toDp())
            }
        }
    assertion.invoke(bounds)
    return this
}

internal fun SemanticsNodeInteraction.assertOnLongClickLabelMatches(
    expectedValue: String
): SemanticsNodeInteraction {
    return assert(
        SemanticsMatcher("onLongClickLabel = '$expectedValue'") {
            it.config.getOrElseNullable(SemanticsActions.OnLongClick) { null }?.label ==
                expectedValue
        }
    )
}

private val SemanticsNode.unclippedBoundsInRoot: Rect
    get() {
        return if (layoutInfo.isPlaced) {
            Rect(positionInRoot, size.toSize())
        } else {
            Dp.Unspecified.value.let { Rect(it, it, it, it) }
        }
    }

/**
 * Returns if this value is equal to the [reference], within a given [tolerance]. If the reference
 * value is [Float.NaN], [Float.POSITIVE_INFINITY] or [Float.NEGATIVE_INFINITY], this only returns
 * true if this value is exactly the same (tolerance is disregarded).
 */
private fun Dp.isWithinTolerance(reference: Dp, tolerance: Dp): Boolean {
    return when {
        reference.isUnspecified -> this.isUnspecified
        reference.value.isInfinite() -> this.value == reference.value
        else -> abs(this.value - reference.value) <= tolerance.value
    }
}

/**
 * Asserts that this value is equal to the given [expected] value.
 *
 * Performs the comparison with the given [tolerance] or the default one if none is provided. It is
 * recommended to use tolerance when comparing positions and size coming from the framework as there
 * can be rounding operation performed by individual layouts so the values can be slightly off from
 * the expected ones.
 *
 * @param expected The expected value to which this one should be equal to.
 * @param subject Used in the error message to identify which item this assertion failed on.
 * @param tolerance The tolerance within which the values should be treated as equal.
 * @throws AssertionError if comparison fails.
 */
internal fun Dp.assertIsEqualTo(expected: Dp, subject: String, tolerance: Dp = Dp(.5f)) {
    if (!isWithinTolerance(expected, tolerance)) {
        // Comparison failed, report the error in DPs
        throw AssertionError("Actual $subject is $this, expected $expected (tolerance: $tolerance)")
    }
}

@RequiresApi(Build.VERSION_CODES.O)
fun ComposeContentTestRule.verifyRoundedButtonTapAnimationEnd(
    baseShape: RoundedCornerShape,
    pressedShape: RoundedCornerShape,
    targetProgress: Float,
    expectedFramesUntilTarget: Int,
    color: @Composable () -> Color,
    antiAliasingGap: Float = 2f,
    releaseAfterTap: Boolean = true,
    content: @Composable (Modifier) -> Unit,
) {
    val expectedAnimationEnd =
        AnimatedRoundedCornerShape(baseShape, pressedShape) { targetProgress }
    var fillColor = Color.Transparent

    setContent {
        fillColor = color()
        content(Modifier.testTag(TEST_TAG))
    }

    mainClock.autoAdvance = false
    onNodeWithTag(TEST_TAG).performTouchInput {
        down(center)
        if (releaseAfterTap) {
            up()
        }
    }

    /**
     * We are manually advancing by a fixed amount of frames since
     * 1) the RoundButton.animateButtonShape is internal and therefore we cannot modify the
     *    animation spec being used. Otherwise, we could set a custom animation time isolated and
     *    known to this test we could wait for.
     * 2) rule.mainClock.waitUntil expects a condition. However, the shape validations for
     *    ImageBitMap only includes of assets
     */
    repeat(expectedFramesUntilTarget) { mainClock.advanceTimeByFrame() }

    onNodeWithTag(TEST_TAG)
        .captureToImage()
        .assertShape(
            density = density,
            horizontalPadding = 0.dp,
            verticalPadding = 0.dp,
            shapeColor = fillColor,
            backgroundColor = Color.Transparent,
            antiAliasingGap = antiAliasingGap,
            shape = expectedAnimationEnd,
        )
}

private fun ImageBitmap.histogram(): MutableMap<Color, Long> {
    val pixels = this.toPixelMap()
    val histogram = mutableMapOf<Color, Long>()
    for (x in 0 until width) {
        for (y in 0 until height) {
            val color = pixels[x, y]
            histogram[color] = histogram.getOrDefault(color, 0) + 1
        }
    }
    return histogram
}

internal enum class Status {
    Enabled,
    Disabled;

    fun enabled() = this == Enabled
}

class StableRef<T>(var value: T)

/**
 * Creates a [HapticFeedback] that can execute a custom code when
 * [HapticFeedback.performHapticFeedback] is triggered.
 */
internal fun hapticFeedback(
    perform: (hapticFeedbackType: HapticFeedbackType) -> Unit
): HapticFeedback =
    object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            perform(hapticFeedbackType)
        }
    }

/**
 * Implementation to be used with [hapticFeedback] to collect all the haptic feedback performed and
 * store in [results].
 */
internal fun collectResultsFromHapticFeedback(
    results: MutableMap<HapticFeedbackType, Int>
): (hapticFeedbackType: HapticFeedbackType) -> Unit = { hapticFeedbackType: HapticFeedbackType ->
    results.merge(hapticFeedbackType, 1, Int::plus)
}

/**
 * Records Compose trace events emitted by [CompositionTracer] so instrumentation tests can verify
 * recomposition counts without relying on public content slots.
 */
@OptIn(InternalComposeTracingApi::class)
internal class CompositionTraceRecorder : CompositionTracer {
    private val events = mutableListOf<String>()

    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        synchronized(events) { events.add(info) }
    }

    override fun traceEventEnd() {}

    override fun isTraceInProgress(): Boolean = true

    fun reset() {
        synchronized(events) { events.clear() }
    }

    fun eventsMatching(predicate: (String) -> Boolean): List<String> =
        synchronized(events) { events.filter(predicate) }

    /**
     * Returns recorded trace events for composables declared directly in [fileName] under the
     * `androidx.wear.compose.material3` package (including subpackages).
     *
     * [fileName] must be a bare file basename including `.kt` (for example, `"Slider.kt"`, not a
     * relative path). Child composables declared in other files (such as `Picker.kt`,
     * `PickerGroup.kt`, or `AnimationSpecUtils.kt`) are not matched.
     */
    fun eventsInMaterial3File(fileName: String): List<String> = eventsMatching {
        it.startsWith("androidx.wear.compose.material3.") && it.contains("($fileName:")
    }
}

private val isCompositionTraceActive = AtomicBoolean(false)

/**
 * Installs a [CompositionTraceRecorder] via [Composer.setTracer] on the UI thread for the duration
 * of [block] and always clears the global tracer on the UI thread in `finally`. Mutates
 * process-global state and throws [IllegalStateException] if nested or called concurrently.
 */
@OptIn(InternalComposeTracingApi::class)
internal fun ComposeContentTestRule.withCompositionTrace(
    block: (CompositionTraceRecorder) -> Unit
) {
    check(isCompositionTraceActive.compareAndSet(false, true)) {
        "withCompositionTrace mutates process-global state and must not be nested."
    }
    val recorder = CompositionTraceRecorder()
    try {
        runOnUiThread { Composer.setTracer(recorder) }
        block(recorder)
    } finally {
        try {
            runOnUiThread { Composer.setTracer(null) }
        } finally {
            isCompositionTraceActive.set(false)
        }
    }
}

/**
 * Advances [ComposeContentTestRule.mainClock] one frame at a time for [frameCount] frames (driving
 * animation frames and any resulting recompositions), then calls
 * [ComposeContentTestRule.waitForIdle] to drain due tasks and await pending measure/layout/draw
 * passes.
 *
 * Callers must set `mainClock.autoAdvance = false` beforehand; otherwise `waitForIdle` drains the
 * animation automatically instead of stopping after [frameCount] frames.
 */
internal fun ComposeContentTestRule.advanceFramesAndWaitForIdle(frameCount: Int) {
    require(frameCount >= 0) { "frameCount must be non-negative, was $frameCount" }
    check(!mainClock.autoAdvance) {
        "Set mainClock.autoAdvance = false before calling advanceFramesAndWaitForIdle."
    }
    repeat(frameCount) { mainClock.advanceTimeByFrame() }
    waitForIdle()
}

private val TouchExplorationDisabledProvider = TouchExplorationStateProvider {
    rememberUpdatedState(false)
}

/**
 * Verifies that a picker's entry `fullyDrawn` spring fade-in animation causes zero recompositions
 * of composables declared in [fileName] after initial composition and first-frame setup effects.
 */
internal fun ComposeContentTestRule.verifyPickerFadeInDoesNotRecompose(
    fileName: String,
    content: @Composable () -> Unit,
) {
    withCompositionTrace { recorder ->
        mainClock.autoAdvance = false
        setContentWithTheme {
            CompositionLocalProvider(
                LocalReduceMotion provides false,
                LocalTouchExplorationStateProvider provides TouchExplorationDisabledProvider,
                content = content,
            )
        }
        // Advance two frames so initial composition and first-frame LaunchedEffects (such as
        // DatePicker's touchExplorationServicesEnabled effect) settle while fullyDrawn is still
        // animating.
        advanceFramesAndWaitForIdle(frameCount = 2)
        assertThat(recorder.eventsInMaterial3File(fileName)).isNotEmpty()
        recorder.reset()

        // Step across the remaining fullyDrawn spring fade-in frames.
        advanceFramesAndWaitForIdle(frameCount = 35)

        assertThat(recorder.eventsInMaterial3File(fileName)).isEmpty()
    }
}

/**
 * Verifies that a picker's entry `fullyDrawn` fade-in animation transitions rendered pixels from
 * fully transparent (showing only the black background), through a mid-fade blend, to displaying
 * [expectedColor] once settled.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal fun ComposeContentTestRule.verifyPickerFadeInUpdatesAlphaPixels(
    expectedColor: Color,
    content: @Composable () -> Unit,
) {
    mainClock.autoAdvance = false
    // Apply systemBarsPadding() so edge-to-edge system bar scrims on API 35+ phone emulators do
    // not overlap the captured region before each picker's Modifier.suppressStatusBar() hides the
    // status bar asynchronously on the host window.
    setContentWithTheme(modifier = Modifier.systemBarsPadding()) {
        ScreenConfiguration(SCREEN_SIZE_SMALL) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black).testTag(TEST_TAG)) {
                CompositionLocalProvider(
                    LocalReduceMotion provides false,
                    LocalTouchExplorationStateProvider provides TouchExplorationDisabledProvider,
                    content = content,
                )
            }
        }
    }
    // Advance one frame so first-frame setup effects run (e.g., DatePicker's
    // touchExplorationServicesEnabled effect) and an accidental reduce-motion snapTo(1f) would
    // already reveal content, while fullyDrawn.animateTo(1f) is still at playTime == 0
    // (alpha == 0f).
    advanceFramesAndWaitForIdle(frameCount = 1)

    onNodeWithTag(TEST_TAG).captureToImage().assertColorInPercentageRange(Color.Black, 100f..100f)

    // Advance partway through the spring fade-in (alpha strictly between 0f and 1f).
    advanceFramesAndWaitForIdle(frameCount = 2)

    onNodeWithTag(TEST_TAG).captureToImage().apply {
        assertColorInPercentageRange(Color.Black, 0.1f..99.9f)
        assertDoesNotContainColor(expectedColor)
    }

    // Advance well past default spring() convergence to alpha == 1f.
    mainClock.advanceTimeBy(1000L)
    waitForIdle()

    onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedColor)
}

/**
 * Logic forked from Wear.MaterialTest writeToDevice - utility for writing an image bitmap to
 * storage on the emulated device. The image can be extract using adb pull, for example: adb pull
 * /storage/emulated/0/Android/data/androidx.wear.compose.test/cache/screenshots/mytest.png
 * /usr/local/username/Desktop/mytest.png
 */
fun ImageBitmap.writeToDevice(testName: String) {
    this.asAndroidBitmap().writeToDevice(testName)
}

private val deviceOutputDirectory
    get() =
        File(InstrumentationRegistry.getInstrumentation().context.externalCacheDir, "screenshots")

private fun Bitmap.writeToDevice(testName: String): File {
    return writeToDevice(testName) {
        compress(Bitmap.CompressFormat.PNG, 0 /*ignored for png*/, it)
    }
}

private fun writeToDevice(testName: String, writeAction: (FileOutputStream) -> Unit): File {
    if (!deviceOutputDirectory.exists() && !deviceOutputDirectory.mkdir()) {
        throw IOException("Could not create folder $deviceOutputDirectory")
    }

    val file = File(deviceOutputDirectory, "$testName.png")
    Log.d("Screenshot", "File path is ${file.absolutePath}")
    try {
        FileOutputStream(file).use { writeAction(it) }
    } catch (e: Exception) {
        throw IOException(
            "Could not write file to storage (path: ${file.absolutePath}). " +
                " Stacktrace: " +
                e.stackTrace
        )
    }
    return file
}
