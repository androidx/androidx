/*
 * Copyright 2025 The Android Open Source Project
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

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScrollProgress
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpec
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpecImpl
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.TransformationVariableSpec
import androidx.wear.compose.material3.lazy.TransformedContainerPainterScope
import androidx.wear.compose.material3.lazy.TransitionAreaProgress
import androidx.wear.compose.material3.lazy.lerp
import androidx.wear.compose.material3.lazy.responsiveTransformationSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ResponsiveTransformationSpecTest {
    private val SPEC1 =
        ResponsiveTransformationSpecImpl(
            200.dp,
            minElementHeightFraction = 0.01f,
            maxElementHeightFraction = 0.02f,
            minTransitionAreaHeightFraction = 0.03f,
            maxTransitionAreaHeightFraction = 0.04f,
            CubicBezierEasing(0.015f, 0.025f, 0.035f, 0.045f),
            TransformationVariableSpec(
                topValue = 0.011f,
                bottomValue = 0.021f,
                transformationZoneEnterFraction = 0.031f,
                transformationZoneExitFraction = 0.041f,
            ),
            TransformationVariableSpec(
                topValue = 0.012f,
                bottomValue = 0.022f,
                transformationZoneEnterFraction = 0.032f,
                transformationZoneExitFraction = 0.042f,
            ),
            TransformationVariableSpec(
                topValue = 0.013f,
                bottomValue = 0.023f,
                transformationZoneEnterFraction = 0.033f,
                transformationZoneExitFraction = 0.043f,
            ),
        )

    private val SPEC2 =
        ResponsiveTransformationSpecImpl(
            220.dp,
            minElementHeightFraction = 0.1f,
            maxElementHeightFraction = 0.2f,
            minTransitionAreaHeightFraction = 0.3f,
            maxTransitionAreaHeightFraction = 0.4f,
            CubicBezierEasing(0.15f, 0.25f, 0.35f, 0.45f),
            TransformationVariableSpec(
                topValue = 0.11f,
                bottomValue = 0.21f,
                transformationZoneEnterFraction = 0.31f,
                transformationZoneExitFraction = 0.41f,
            ),
            TransformationVariableSpec(
                topValue = 0.12f,
                bottomValue = 0.22f,
                transformationZoneEnterFraction = 0.32f,
                transformationZoneExitFraction = 0.42f,
            ),
            TransformationVariableSpec(
                topValue = 0.13f,
                bottomValue = 0.23f,
                transformationZoneEnterFraction = 0.33f,
                transformationZoneExitFraction = 0.43f,
            ),
        )

    private val SPECS = listOf(SPEC1, SPEC2)

    @Test fun responsive_spec_coerced_to_min_screen_size() = check_responsive_spec(180.dp, SPEC1)

    @Test fun responsive_spec_for_min_screen_size() = check_responsive_spec(200.dp, SPEC1)

    @Test fun responsive_spec_for_max_screen_size() = check_responsive_spec(220.dp, SPEC2)

    @Test fun responsive_spec_coerced_to_max_screen_size() = check_responsive_spec(221.dp, SPEC2)

    @Test
    fun responsive_spec_for_mid_screen_size() {
        val spec = responsiveTransformationSpec(210.dp, SPECS)

        assertEquals(0.055f, spec.minElementHeightFraction, EPSILON)
        assertEquals(0.11f, spec.maxElementHeightFraction, EPSILON)
        assertEquals(0.165f, spec.minTransitionAreaHeightFraction, EPSILON)
        assertEquals(0.22f, spec.maxTransitionAreaHeightFraction, EPSILON)
        assertEquals(0.066f, spec.contentAlpha.topValue, EPSILON)
        assertEquals(0.121f, spec.contentAlpha.bottomValue, EPSILON)
        assertEquals(0.176f, spec.contentAlpha.transformationZoneEnterFraction, EPSILON)
        assertEquals(0.231f, spec.contentAlpha.transformationZoneExitFraction, EPSILON)
    }

    @Test(expected = IllegalArgumentException::class)
    fun responsive_with_no_spec() {
        responsiveTransformationSpec(200.dp, emptyList())
    }

    @Test
    fun responsive_with_one_spec() {
        val specs1 = listOf(SPEC1)

        assertEquals(SPEC1, responsiveTransformationSpec(199.dp, specs1))
        assertEquals(SPEC1, responsiveTransformationSpec(200.dp, specs1))
        assertEquals(SPEC1, responsiveTransformationSpec(201.dp, specs1))
    }

    @Test
    fun responsive_with_three_specs() {
        fun makeSpec(
            screenSize: Dp,
            minElementHeight: Float,
            maxElementHeight: Float,
            maxTransitionArea: Float,
        ) =
            ResponsiveTransformationSpecImpl(
                screenSize,
                minElementHeightFraction = minElementHeight,
                maxElementHeightFraction = maxElementHeight,
                minTransitionAreaHeightFraction = 0.7f,
                maxTransitionAreaHeightFraction = maxTransitionArea,
                CubicBezierEasing(0.15f, 0.25f, 0.35f, 0.45f),
                TransformationVariableSpec(
                    topValue = 0.11f,
                    bottomValue = 0.21f,
                    transformationZoneEnterFraction = 0.31f,
                    transformationZoneExitFraction = 0.41f,
                ),
                TransformationVariableSpec(
                    topValue = 0.12f,
                    bottomValue = 0.22f,
                    transformationZoneEnterFraction = 0.32f,
                    transformationZoneExitFraction = 0.42f,
                ),
                TransformationVariableSpec(
                    topValue = 0.13f,
                    bottomValue = 0.23f,
                    transformationZoneEnterFraction = 0.33f,
                    transformationZoneExitFraction = 0.43f,
                ),
            )

        val specs3 =
            listOf(
                makeSpec(100.dp, 0.01f, 0.02f, 0.04f),
                makeSpec(200.dp, 0.1f, 0.2f, 0.4f),
                makeSpec(300.dp, 0.5f, 0.6f, 0.7f),
            )

        assertEquals(specs3.first(), responsiveTransformationSpec(100.dp, specs3))
        assertEquals(
            0.11f,
            responsiveTransformationSpec(150.dp, specs3).maxElementHeightFraction,
            EPSILON,
        )
        assertEquals(
            0.1f,
            responsiveTransformationSpec(200.dp, specs3).minElementHeightFraction,
            EPSILON,
        )
        assertEquals(
            0.55f,
            responsiveTransformationSpec(250.dp, specs3).maxTransitionAreaHeightFraction,
            EPSILON,
        )
        assertEquals(specs3.last(), responsiveTransformationSpec(300.dp, specs3))
    }

    @Test
    fun responsive_transformation_spec_respects_custom_target_value() {
        val spec =
            ResponsiveTransformationSpec.smallScreen(
                minElementHeightFraction = 0.2f,
                maxElementHeightFraction = 0.6f,
                minTransitionAreaHeightFraction = 0.5f,
                maxTransitionAreaHeightFraction = 0.5f,
                easing = LinearEasing,
                containerAlpha =
                    TransformationVariableSpec(
                        topValue = 0.25f,
                        targetValue = 0.75f,
                        bottomValue = 0.35f,
                    ),
                contentAlpha =
                    TransformationVariableSpec(
                        topValue = 0.2f,
                        targetValue = 0.6f,
                        bottomValue = 0.4f,
                    ),
                scale =
                    TransformationVariableSpec(
                        topValue = 0.5f,
                        targetValue = 0.8f,
                        bottomValue = 0.5f,
                    ),
            )
        val centerProgress =
            TransformingLazyColumnItemScrollProgress(
                topOffsetFraction = 0.45f,
                bottomOffsetFraction = 0.55f,
            )
        val topHalfwayProgress =
            TransformingLazyColumnItemScrollProgress(
                topOffsetFraction = 0.125f,
                bottomOffsetFraction = 0.25f,
            )
        val bottomHalfwayProgress =
            TransformingLazyColumnItemScrollProgress(
                topOffsetFraction = 0.75f,
                bottomOffsetFraction = 0.875f,
            )

        val centerContainerLayer =
            GraphicsLayerScope().apply {
                with(spec) { applyContainerTransformation(centerProgress) }
            }
        val centerContentLayer =
            GraphicsLayerScope().apply { with(spec) { applyContentTransformation(centerProgress) } }
        val topHalfwayContainerLayer =
            GraphicsLayerScope().apply {
                with(spec) { applyContainerTransformation(topHalfwayProgress) }
            }
        val topHalfwayContentLayer =
            GraphicsLayerScope().apply {
                with(spec) { applyContentTransformation(topHalfwayProgress) }
            }
        val bottomHalfwayContainerLayer =
            GraphicsLayerScope().apply {
                with(spec) { applyContainerTransformation(bottomHalfwayProgress) }
            }
        val bottomHalfwayContentLayer =
            GraphicsLayerScope().apply {
                with(spec) { applyContentTransformation(bottomHalfwayProgress) }
            }

        assertEquals(80, spec.getTransformedHeight(100, centerProgress))
        assertEquals(0.75f, centerContainerLayer.alpha, EPSILON)
        assertEquals(0.8f, centerContainerLayer.scaleX, EPSILON)
        assertEquals(0.8f, centerContainerLayer.scaleY, EPSILON)
        assertEquals(0.6f, centerContentLayer.alpha, EPSILON)
        assertEquals(65, spec.getTransformedHeight(100, topHalfwayProgress))
        assertEquals(0.5f, topHalfwayContainerLayer.alpha, EPSILON)
        assertEquals(0.65f, topHalfwayContainerLayer.scaleX, EPSILON)
        assertEquals(0.65f, topHalfwayContainerLayer.scaleY, EPSILON)
        assertEquals(0.4f, topHalfwayContentLayer.alpha, EPSILON)
        assertEquals(65, spec.getTransformedHeight(100, bottomHalfwayProgress))
        assertEquals(0.55f, bottomHalfwayContainerLayer.alpha, EPSILON)
        assertEquals(0.65f, bottomHalfwayContainerLayer.scaleX, EPSILON)
        assertEquals(0.65f, bottomHalfwayContainerLayer.scaleY, EPSILON)
        assertEquals(0.5f, bottomHalfwayContentLayer.alpha, EPSILON)
    }

    @Test
    fun responsive_spec_equals_and_hashCode_includes_screenSize() {
        val spec192 = ResponsiveTransformationSpec.smallScreen(screenSize = 192.dp)
        val spec192Duplicate = ResponsiveTransformationSpec.smallScreen(screenSize = 192.dp)
        val spec220 = ResponsiveTransformationSpec.smallScreen(screenSize = 220.dp)
        val minusOneHashEasing =
            object : Easing {
                override fun transform(fraction: Float): Float = fraction

                override fun hashCode(): Int = -1
            }
        val specScaleA =
            ResponsiveTransformationSpec.smallScreen(
                easing = minusOneHashEasing,
                scale = TransformationVariableSpec(0.5f),
            )
        val specScaleB =
            ResponsiveTransformationSpec.smallScreen(
                easing = minusOneHashEasing,
                scale = TransformationVariableSpec(0.7f),
            )

        assertEquals(spec192, spec192Duplicate)
        assertEquals(spec192.hashCode(), spec192Duplicate.hashCode())
        assertNotEquals(spec192, spec220)
        assertNotEquals(spec192.hashCode(), spec220.hashCode())
        assertNotEquals(specScaleA.hashCode(), specScaleB.hashCode())
    }

    @Test
    fun transitionAreaProgress_zonesAndClamping() {
        assertFalse(TransitionAreaProgress.None.isInTopTransitionArea)
        assertEquals(1f, TransitionAreaProgress.None.progress, EPSILON)

        val topNegative = TransitionAreaProgress.Top(-0.2f)
        assertTrue(topNegative.isInTopTransitionArea)
        assertEquals(-0.2f, topNegative.progress, EPSILON)

        val topStart = TransitionAreaProgress.Top(0f)
        assertTrue(topStart.isInTopTransitionArea)
        assertEquals(0f, topStart.progress, EPSILON)

        val topMid = TransitionAreaProgress.Top(0.4f)
        assertTrue(topMid.isInTopTransitionArea)
        assertEquals(0.4f, topMid.progress, EPSILON)

        val topClamped = TransitionAreaProgress.Top(1.5f)
        assertFalse(topClamped.isInTopTransitionArea)
        assertEquals(1f, topClamped.progress, EPSILON)

        val bottomNegative = TransitionAreaProgress.Bottom(-0.2f)
        assertFalse(bottomNegative.isInTopTransitionArea)
        assertEquals(-0.2f, bottomNegative.progress, EPSILON)

        val bottomStart = TransitionAreaProgress.Bottom(0f)
        assertFalse(bottomStart.isInTopTransitionArea)
        assertEquals(0f, bottomStart.progress, EPSILON)

        val bottomMid = TransitionAreaProgress.Bottom(0.3f)
        assertFalse(bottomMid.isInTopTransitionArea)
        assertEquals(0.3f, bottomMid.progress, EPSILON)

        val bottomClamped = TransitionAreaProgress.Bottom(1.5f)
        assertFalse(bottomClamped.isInTopTransitionArea)
        assertEquals(1f, bottomClamped.progress, EPSILON)
    }

    @Test
    fun responsiveSpec_tallItem_clampsTransitionAreaToPreventOverlap() {
        // Large transition area (0.8f) exceeds half of (screen + tall item height); the overlap
        // guard caps scalingLine to (1 + relativeItemHeight) / 2 = (1 + 0.4) / 2 = 0.7f.
        val spec =
            ResponsiveTransformationSpec.smallScreen(
                minElementHeightFraction = 0.2f,
                maxElementHeightFraction = 0.4f,
                minTransitionAreaHeightFraction = 0.4f,
                maxTransitionAreaHeightFraction = 0.8f,
                easing = LinearEasing,
                scale = TransformationVariableSpec(topValue = 0.2f, targetValue = 1.0f),
            ) as ResponsiveTransformationSpecImpl

        // Symmetric tall item at top = 0.3, bottom = 0.7: both top (0.7 / 0.7 = 1.0) and bottom
        // ((1 - 0.3) / 0.7 = 1.0) reach targetValue cleanly.
        val centeredTall = TransformingLazyColumnItemScrollProgress(0.3f, 0.7f)
        assertEquals(100, spec.getTransformedHeight(100, centeredTall))

        // Tall item shifted slightly above center (top = 0.1, bottom = 0.5 -> bottomFraction <
        // 1 - topFraction): scalingLine = 0.7f -> TransitionAreaProgress.Top(0.5 / 0.7) ->
        // scale = 0.2 + 0.8 * (5 / 7) = 0.7714... -> ceil(77.14) = 78.
        val topShiftedTall = TransformingLazyColumnItemScrollProgress(0.1f, 0.5f)
        assertEquals(78, spec.getTransformedHeight(100, topShiftedTall))
    }

    @Test
    fun transitionAreaProgress_compute_respectsZonesCustomTargetAsymmetryAndEasing() {
        val variable =
            TransformationVariableSpec(
                topValue = 0.2f,
                targetValue = 0.8f,
                bottomValue = 0.4f,
                transformationZoneEnterFraction = 0.2f,
                transformationZoneExitFraction = 0.6f,
            )
        val quadraticEasing = Easing { it * it }

        // Top zone: negative progress (-0.2 -> 0f), before enter (0.1 -> 0f), midpoint (0.4 ->
        // t=0.5, eased=0.25), after exit (0.8 -> 1f).
        assertEquals(
            0.2f,
            TransitionAreaProgress.Top(-0.2f).compute(variable, LinearEasing),
            EPSILON,
        )
        assertEquals(
            0.2f,
            TransitionAreaProgress.Top(0.1f).compute(variable, quadraticEasing),
            EPSILON,
        )
        assertEquals(
            0.35f,
            TransitionAreaProgress.Top(0.4f).compute(variable, quadraticEasing),
            EPSILON,
        )
        assertEquals(
            0.8f,
            TransitionAreaProgress.Top(0.8f).compute(variable, quadraticEasing),
            EPSILON,
        )

        // Bottom zone uses bottomValue = 0.4f.
        assertEquals(
            0.4f,
            TransitionAreaProgress.Bottom(-0.2f).compute(variable, LinearEasing),
            EPSILON,
        )
        assertEquals(
            0.4f,
            TransitionAreaProgress.Bottom(0.1f).compute(variable, quadraticEasing),
            EPSILON,
        )
        assertEquals(
            0.5f,
            TransitionAreaProgress.Bottom(0.4f).compute(variable, quadraticEasing),
            EPSILON,
        )
        assertEquals(
            0.8f,
            TransitionAreaProgress.Bottom(0.8f).compute(variable, quadraticEasing),
            EPSILON,
        )
    }

    @Test
    fun transformationVariableSpec_copyEqualsAndHashCode() {
        val base = TransformationVariableSpec(0.2f, 0.8f, 0.4f, 0.1f, 0.9f)
        val copy = base.copy(bottomValue = 0.5f)

        assertEquals(base, base.copy())
        assertEquals(base.hashCode(), base.copy().hashCode())
        assertFalse(base.equals(null))
        assertFalse(base.equals("other"))
        assertNotEquals(base, copy)
        assertEquals(0.5f, copy.bottomValue, EPSILON)
        assertNotEquals(base, base.copy(topValue = 0.3f))
        assertNotEquals(base, base.copy(targetValue = 0.7f))
        assertNotEquals(base, base.copy(transformationZoneEnterFraction = 0.2f))
        assertNotEquals(base, base.copy(transformationZoneExitFraction = 0.8f))
    }

    @Test
    fun transformationVariableSpec_lerp() {
        val base = TransformationVariableSpec(0.2f, 0.8f, 0.4f, 0.1f, 0.9f)
        val end = TransformationVariableSpec(0.6f, 1.0f, 0.8f, 0.3f, 0.5f)

        assertEquals(base, lerp(base, end, 0f))
        assertEquals(end, lerp(base, end, 1f))
        val mid = lerp(base, end, 0.5f)
        assertEquals(0.4f, mid.topValue, EPSILON)
        assertEquals(0.9f, mid.targetValue, EPSILON)
        assertEquals(0.6f, mid.bottomValue, EPSILON)
        assertEquals(0.2f, mid.transformationZoneEnterFraction, EPSILON)
        assertEquals(0.7f, mid.transformationZoneExitFraction, EPSILON)
    }

    @Test
    fun transformationVariableSpec_invalidZoneFractions_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            TransformationVariableSpec(0.5f, transformationZoneEnterFraction = -0.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TransformationVariableSpec(0.5f, transformationZoneEnterFraction = 1.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TransformationVariableSpec(0.5f, transformationZoneExitFraction = -0.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TransformationVariableSpec(0.5f, transformationZoneExitFraction = 1.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TransformationVariableSpec(
                0.5f,
                transformationZoneEnterFraction = 0.6f,
                transformationZoneExitFraction = 0.6f,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            TransformationVariableSpec(
                0.5f,
                transformationZoneEnterFraction = 0.7f,
                transformationZoneExitFraction = 0.3f,
            )
        }
    }

    @Test
    fun noOpTransformationSpec_preservesHeightAndLeavesGraphicsLayerNeutral() {
        val noOp: TransformationSpec = ResponsiveTransformationSpec.NoOpTransformationSpec
        val edgeProgress = TransformingLazyColumnItemScrollProgress(0.0f, 0.2f)

        // Verify transformed height is unchanged
        assertEquals(120, noOp.getTransformedHeight(120, edgeProgress))

        // Verify content and container graphics layers remain neutral
        val contentLayer =
            GraphicsLayerScope().apply { with(noOp) { applyContentTransformation(edgeProgress) } }
        val containerLayer =
            GraphicsLayerScope().apply {
                with(noOp) { applyContainerTransformation(edgeProgress) }
            }
        assertEquals(CompositingStrategy.Auto, contentLayer.compositingStrategy)
        assertEquals(CompositingStrategy.Auto, containerLayer.compositingStrategy)
        assertEquals(1f, contentLayer.alpha, EPSILON)
        assertEquals(1f, containerLayer.alpha, EPSILON)
        assertEquals(1f, containerLayer.scaleX, EPSILON)
        assertEquals(1f, containerLayer.scaleY, EPSILON)
        assertEquals(0f, containerLayer.translationY, EPSILON)

        // Verify container painter is returned unchanged
        val originalPainter = ColorPainter(Color.Red)
        val painterScope =
            object : TransformedContainerPainterScope {
                override val DrawScope.scrollProgress
                    get() = edgeProgress

                override val DrawScope.itemHeight
                    get() = 50f
            }
        val returnedPainter =
            with(noOp) {
                painterScope.createTransformedContainerPainter(
                    painter = originalPainter,
                    shape = RectangleShape,
                    border = BorderStroke(1.dp, Color.White),
                )
            }
        assertSame(originalPainter, returnedPainter)
    }

    @Test
    fun responsiveTransformationSpec_unspecifiedScrollProgress_returnsUnscaledHeightAndNeutralLayer() {
        val defaultSpec = ResponsiveTransformationSpec.smallScreen()
        val unspecified = TransformingLazyColumnItemScrollProgress.Unspecified

        // Verify height is preserved with unspecified scroll progress
        assertEquals(140, defaultSpec.getTransformedHeight(140, unspecified))

        // Verify graphics layers remain neutral with non-identity targetValues (so
        // removing the `if (scrollProgress.isUnspecified) return` guard would mutate
        // alpha/scale/translationY as well as compositingStrategy)
        val customTargetSpec =
            ResponsiveTransformationSpec.smallScreen(
                containerAlpha = TransformationVariableSpec(topValue = 0.5f, targetValue = 0.7f),
                contentAlpha = TransformationVariableSpec(topValue = 0.5f, targetValue = 0.6f),
                scale = TransformationVariableSpec(topValue = 0.5f, targetValue = 0.8f),
            )
        val contentLayer =
            GraphicsLayerScope().apply {
                with(customTargetSpec) { applyContentTransformation(unspecified) }
            }
        val containerLayer =
            GraphicsLayerScope().apply {
                with(customTargetSpec) { applyContainerTransformation(unspecified) }
            }
        assertEquals(CompositingStrategy.Auto, contentLayer.compositingStrategy)
        assertEquals(CompositingStrategy.Auto, containerLayer.compositingStrategy)
        assertEquals(1f, contentLayer.alpha, EPSILON)
        assertEquals(1f, containerLayer.alpha, EPSILON)
        assertEquals(1f, containerLayer.scaleX, EPSILON)
        assertEquals(1f, containerLayer.scaleY, EPSILON)
        assertEquals(0f, containerLayer.translationY, EPSILON)
    }

    @Test
    fun responsiveTransformationSpecImpl_invalidFractions_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            ResponsiveTransformationSpec.smallScreen(
                minElementHeightFraction = 0.6f,
                maxElementHeightFraction = 0.2f,
            )
        }
    }

    private val EPSILON = 1e-5f

    private fun check_responsive_spec(
        screenSize: Dp,
        expectedSpec: ResponsiveTransformationSpecImpl,
    ) {
        val spec = responsiveTransformationSpec(screenSize, SPECS)

        assertEquals(expectedSpec, spec)
    }
}
