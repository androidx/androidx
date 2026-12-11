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

package androidx.navigation3.ui

import android.content.res.Configuration
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.MutableContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Internal copy of Material 3's HorizontalSharedAxisNavigationTransitions used as the default
 * transitions for [NavDisplay].
 */
internal object HorizontalSharedAxisNavigationTransitions {

    val scrimColor: Color
        @Composable
        @ReadOnlyComposable
        get() {
            val isDark =
                (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            return Color.Black.copy(alpha = if (isDark) ScrimAlphaDark else ScrimAlphaLight)
        }

    fun forwardTransform(): ContentTransform {
        return ((slideInHorizontally { (it * SlideFraction).toInt() } +
            fadeIn(animationSpec = FadeAnimationSpec)) togetherWith
            (slideOutHorizontally { (-it * SlideFraction).toInt() } +
                fadeOut(animationSpec = FadeAnimationSpec)))
    }

    fun backwardTransform(): ContentTransform {
        return ((slideInHorizontally { (-it * SlideFraction).toInt() } +
                fadeIn(animationSpec = FadeAnimationSpec)) togetherWith
                (slideOutHorizontally { (it * SlideFraction).toInt() } +
                    scaleOut(targetScale = 1f) +
                    fadeOut(animationSpec = FadeAnimationSpec)))
            .apply { targetContentZIndex = BackwardTargetContentZIndex }
    }

    fun predictiveBackTransform(
        backEvent: () -> NavigationEvent,
        density: Density,
        scrimColor: Color,
    ): MutableContentTransform {
        val displayBoundsMarginPx = with(density) { DisplayBoundsMargin.toPx() }
        val initialTouchY = backEvent().touchY

        return MutableContentTransform(targetVeilMatchParentSize = true) {
            initialContentTransform { fullSize ->
                val event = backEvent()
                val rawYDelta = event.touchY - initialTouchY
                val easedProgress = PredictiveBackEasing.transform(event.progress)
                val currentScale = 1f - (easedProgress * ScaleProgressMultiplier)
                val pivotFractionX =
                    when (event.swipeEdge) {
                        NavigationEvent.EDGE_RIGHT -> PivotFractionXRightEdge
                        else -> PivotFractionXDefault
                    }

                alpha = 1f
                scale = currentScale
                offset =
                    calculateSlideOffset(
                        fullSize = fullSize,
                        currentScale = currentScale,
                        rawYDelta = rawYDelta,
                        displayBoundsMargin = displayBoundsMarginPx,
                        pivotFractionX = pivotFractionX,
                    )
            }
            targetContentTransform { fullSize ->
                val event = backEvent()
                val rawYDelta = event.touchY - initialTouchY
                val easedProgress = PredictiveBackEasing.transform(event.progress)
                val baseScale = 1f - (easedProgress * ScaleProgressMultiplier)

                alpha = 1f
                veil = scrimColor
                scale = baseScale - TargetScaleDelta
                val verticalOffset =
                    calculateSlideOffset(
                        fullSize = fullSize,
                        currentScale = baseScale,
                        rawYDelta = rawYDelta,
                        displayBoundsMargin = displayBoundsMarginPx,
                    )
                offset =
                    IntOffset(x = (-SlideFraction * fullSize.width).toInt(), y = verticalOffset.y)
            }
            sharedElementProgress { backEvent().progress }
        }
    }

    private const val ScrimAlphaLight = 0.2f
    private const val ScrimAlphaDark = 0.8f
    private const val SlideFraction = 0.2f
    private const val TargetScaleDelta = 0.05f
    private const val BackwardTargetContentZIndex = -10f
    private const val PivotFractionXRightEdge = 0.5f
    private const val PivotFractionXDefault = 0.9f
    private const val FadeDurationMillis = 90
    private const val FadeDelayMillis = 50
    private val FadeAnimationSpec =
        tween<Float>(
            durationMillis = FadeDurationMillis,
            delayMillis = FadeDelayMillis,
            easing = LinearEasing,
        )
}

private val PredictiveBackEasing: Easing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
private const val ScaleProgressMultiplier = 0.15f
private val DisplayBoundsMargin = 8.dp

private fun calculateSlideOffset(
    fullSize: IntSize,
    currentScale: Float,
    rawYDelta: Float,
    displayBoundsMargin: Float,
    pivotFractionX: Float = 0.5f,
): IntOffset {
    val horizontalOffsetPx = (1f - currentScale) * (pivotFractionX - 0.5f) * fullSize.width
    val verticalOffsetPx =
        calculateDampedVerticalOffset(
            rawYDelta = rawYDelta,
            containerHeight = fullSize.height.toFloat(),
            currentScale = currentScale,
            displayBoundsMargin = displayBoundsMargin,
        )
    return IntOffset(horizontalOffsetPx.toInt(), verticalOffsetPx.toInt())
}

private fun calculateDampedVerticalOffset(
    rawYDelta: Float,
    containerHeight: Float,
    currentScale: Float,
    displayBoundsMargin: Float,
): Float {
    if (containerHeight <= 0f) return 0f
    val maxDeltaY =
        max(0f, (containerHeight - (containerHeight * currentScale)) / 2f - displayBoundsMargin)
    val deltaYRatio = min(1f, abs(rawYDelta) / (containerHeight / 2f))
    val interpolatedRatio = 1f - (1f - deltaYRatio) * (1f - deltaYRatio) // Quadratic decelerate
    val yDirection = if (rawYDelta < 0f) -1f else 1f
    return maxDeltaY * interpolatedRatio * yDirection
}
