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

package androidx.compose.ui.benchmark

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.LayeredComposeTestCase
import androidx.compose.testutils.ToggleableTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.benchmark.benchmarkDrawPerf
import androidx.compose.testutils.benchmark.benchmarkFirstDraw
import androidx.compose.testutils.benchmark.toggleStateBenchmarkDraw
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.filters.LargeTest
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Measures [Modifier.innerShadow] node and invalidation performance (shape and blur-radius scaling
 * is covered at the painter level by `InnerShadowPainterBenchmark`):
 * - [firstDraw_coldMaskGeneration]: Cold first-draw cost (shadow renderer creation + blurred mask
 *   generation).
 * - [warmRedraw_valueOverload] / [warmRedraw_blockOverload]: Compares warm redraw cost of
 *   `innerShadow(shape, shadow)` vs `innerShadow(shape) { ... }`.
 * - [radiusChange_regeneratesShadow] / [offsetChange_regeneratesShadow]: Redraw cost when toggling
 *   blur radius or offset inside the lambda overload. Unlike `dropShadow` (where `offset` only
 *   translates the cached bitmap), an inner shadow's `offset` is baked into its blurred cutout
 *   mask, so both regenerate the mask.
 */
@LargeTest
@RunWith(JUnit4::class)
class InnerShadowModifierBenchmark {

    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    /** Cold first-draw cost: shadow mask generation + cache population. */
    @Test
    fun firstDraw_coldMaskGeneration() = benchmarkRule.benchmarkFirstDraw {
        InnerShadowSimpleTestCase()
    }

    /** Warm redraw cost of the static `Modifier.innerShadow(shape, shadow)` overload. */
    @Test
    @Ignore(
        "b/591584214: Blocked on benchmarkDrawPerf not calling invalidateDescendants() on Compose root layer."
    )
    fun warmRedraw_valueOverload() = benchmarkRule.benchmarkDrawPerf { InnerShadowSimpleTestCase() }

    /** Warm redraw cost of the lambda `Modifier.innerShadow(shape) { ... }` overload. */
    @Test
    @Ignore(
        "b/591584214: Blocked on benchmarkDrawPerf not calling invalidateDescendants() on Compose root layer."
    )
    fun warmRedraw_blockOverload() = benchmarkRule.benchmarkDrawPerf { InnerShadowBlockTestCase() }

    /** Redraw cost when changing the blur radius in the block overload (regenerates the mask). */
    @Test
    fun radiusChange_regeneratesShadow() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { InnerShadowRadiusToggleTestCase() },
            toggleCausesRecompose = false,
        )
    }

    /** Redraw cost when changing the shadow offset in the block overload (regenerates the mask). */
    @Test
    fun offsetChange_regeneratesShadow() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { InnerShadowOffsetToggleTestCase() },
            toggleCausesRecompose = false,
        )
    }
}

private val BoxSize: Dp
    get() = 100.dp

private val DefaultRadius: Dp
    get() = 8.dp

private val SmallRadius: Dp
    get() = 4.dp

private val LargeRadius: Dp
    get() = 5.dp

private val ZeroOffset: Dp
    get() = 0.dp

private val ShiftedOffset: Dp
    get() = 8.dp

private class InnerShadowSimpleTestCase : LayeredComposeTestCase() {

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .innerShadow(RectangleShape, Shadow(radius = DefaultRadius, color = Color.Black))
                .background(Color.LightGray)
        )
    }
}

private class InnerShadowBlockTestCase : LayeredComposeTestCase() {

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .innerShadow(RectangleShape) {
                    radius = DefaultRadius.toPx()
                    color = Color.Black
                }
                .background(Color.LightGray)
        )
    }
}

private class InnerShadowRadiusToggleTestCase : LayeredComposeTestCase(), ToggleableTestCase {

    private var radiusState by mutableStateOf(SmallRadius)
    private var shadowContext: ShadowContext? = null

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .innerShadow(RectangleShape) { radius = radiusState.toPx() }
                .background(Color.LightGray)
        )
    }

    @Composable
    override fun ContentWrappers(content: @Composable () -> Unit) {
        shadowContext = LocalGraphicsContext.current.shadowContext
        content()
    }

    override fun toggleState() {
        shadowContext?.clearCache()
        radiusState = if (radiusState == SmallRadius) LargeRadius else SmallRadius
    }
}

private class InnerShadowOffsetToggleTestCase : LayeredComposeTestCase(), ToggleableTestCase {

    private var offsetState by mutableStateOf(ZeroOffset)
    private var shadowContext: ShadowContext? = null

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .innerShadow(RectangleShape) {
                    radius = DefaultRadius.toPx()
                    offset = Offset(offsetState.toPx(), offsetState.toPx())
                }
                .background(Color.LightGray)
        )
    }

    @Composable
    override fun ContentWrappers(content: @Composable () -> Unit) {
        shadowContext = LocalGraphicsContext.current.shadowContext
        content()
    }

    override fun toggleState() {
        shadowContext?.clearCache()
        offsetState = if (offsetState == ZeroOffset) ShiftedOffset else ZeroOffset
    }
}
