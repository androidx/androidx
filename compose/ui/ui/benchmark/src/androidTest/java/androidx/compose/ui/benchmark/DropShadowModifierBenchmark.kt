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
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.dp
import androidx.test.filters.LargeTest
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Measures `Modifier.dropShadow` node and invalidation performance (shape and blur radius scaling
 * is covered at the painter level by `DropShadowPainterBenchmark`):
 * - [firstDraw_coldBitmapGeneration]: Cold first-draw cost (shadow renderer creation + blur bitmap
 *   generation).
 * - [warmRedraw_valueOverload] / [warmRedraw_blockOverload]: Compares warm redraw cost of
 *   `dropShadow(shape, shadow)` vs `dropShadow(shape) { ... }`.
 * - [radiusChange_regeneratesShadow]: Redraw cost when toggling blur radius inside the lambda
 *   overload (invalidates the cache key via `ObserverModifierNode` and regenerates the blur bitmap
 *   without recomposition).
 * - [offsetChange_reusesCachedShadow]: Redraw cost when toggling shadow offset inside the lambda
 *   overload (invalidates draw without recomposition while reusing the cached blur bitmap via
 *   canvas translation).
 */
@LargeTest
@RunWith(JUnit4::class)
class DropShadowModifierBenchmark {

    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    /** Cold first-draw cost: blur bitmap generation + cache population. */
    @Test
    fun firstDraw_coldBitmapGeneration() = benchmarkRule.benchmarkFirstDraw {
        DropShadowSimpleTestCase()
    }

    /** Warm redraw cost of the value overload `dropShadow(shape, shadow)`. */
    @Test
    @Ignore(
        "b/591584214: Blocked on benchmarkDrawPerf not calling invalidateDescendants() on Compose root layer."
    )
    fun warmRedraw_valueOverload() = benchmarkRule.benchmarkDrawPerf { DropShadowSimpleTestCase() }

    /** Warm redraw cost of the lambda overload `dropShadow(shape) { ... }`. */
    @Test
    @Ignore(
        "b/591584214: Blocked on benchmarkDrawPerf not calling invalidateDescendants() on Compose root layer."
    )
    fun warmRedraw_blockOverload() = benchmarkRule.benchmarkDrawPerf { DropShadowBlockTestCase() }

    /**
     * Redraw cost when changing the blur radius in the block overload. Changing the radius alters
     * the cache key and regenerates the shadow bitmap during draw without recomposition.
     */
    @Test
    fun radiusChange_regeneratesShadow() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { DropShadowRadiusToggleTestCase() },
            toggleCausesRecompose = false,
        )
    }

    /**
     * Redraw cost when changing the shadow offset in the block overload. Because drop shadow offset
     * only translates the cached shadow bitmap, no blur regeneration occurs.
     */
    @Test
    fun offsetChange_reusesCachedShadow() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { DropShadowOffsetToggleTestCase() },
            toggleCausesRecompose = false,
        )
    }
}

private class DropShadowSimpleTestCase : LayeredComposeTestCase() {

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .dropShadow(RectangleShape, Shadow(radius = DefaultRadius, color = ShadowColor))
                .background(BoxBackgroundColor)
        )
    }
}

private class DropShadowBlockTestCase : LayeredComposeTestCase() {

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .dropShadow(RectangleShape) {
                    radius = DefaultRadius.toPx()
                    color = ShadowColor
                }
                .background(BoxBackgroundColor)
        )
    }
}

private class DropShadowRadiusToggleTestCase : LayeredComposeTestCase(), ToggleableTestCase {

    private var radiusState by mutableStateOf(SmallRadius)
    private var shadowContext: ShadowContext? = null

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .dropShadow(RectangleShape) { radius = radiusState.toPx() }
                .background(BoxBackgroundColor)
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

private class DropShadowOffsetToggleTestCase : LayeredComposeTestCase(), ToggleableTestCase {

    private var offsetState by mutableStateOf(ZeroOffset)

    @Composable
    override fun MeasuredContent() {
        Box(
            Modifier.size(BoxSize)
                .dropShadow(RectangleShape) {
                    radius = DefaultRadius.toPx()
                    offset = Offset(offsetState.toPx(), offsetState.toPx())
                }
                .background(BoxBackgroundColor)
        )
    }

    override fun toggleState() {
        offsetState = if (offsetState == ZeroOffset) ToggledOffset else ZeroOffset
    }
}

private val BoxSize
    get() = 100.dp
private val DefaultRadius
    get() = 8.dp
private val SmallRadius
    get() = 4.dp
private val LargeRadius
    get() = 5.dp
private val ZeroOffset
    get() = 0.dp
private val ToggledOffset
    get() = 8.dp
private val BoxBackgroundColor
    get() = Color.LightGray
private val ShadowColor
    get() = Color.Black
