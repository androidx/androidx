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

package androidx.compose.ui.graphics.benchmark

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.benchmark.junit4.BenchmarkRule
import androidx.benchmark.junit4.measureRepeatedOnMainThread
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.shadow.InnerShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.LargeTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Benchmarks for [InnerShadowPainter] recording into a [GraphicsLayer] across different shapes and
 * blur radii.
 *
 * Isolates shape and blur-radius scaling (`Rectangle`, `RoundedCorner`, `GenericPath`) as well as
 * the difference between creating an uncached painter via the public constructor and sharing cached
 * shadow masks via a [ShadowContext].
 *
 * UI modifier node costs (`Modifier.innerShadow`) and property invalidations
 * (`radiusChange_regeneratesShadow`, `offsetChange_regeneratesShadow`) are covered separately in
 * `InnerShadowModifierBenchmark`.
 */
@LargeTest
@RunWith(Parameterized::class)
class InnerShadowPainterBenchmark(private val shapeName: String, private val radius: Int) {
    companion object {
        private val LayerSize: IntSize
            get() = IntSize(300, 200)

        private val DrawSize: Size
            get() = LayerSize.toSize()

        private val CornerRadiusSize: Dp
            get() = 16.dp

        @JvmStatic
        @Parameterized.Parameters(name = "shape={0}, radius={1}")
        fun data() =
            listOf(
                arrayOf<Any>("Rectangle", 16),
                arrayOf<Any>("RoundedCorner", 16),
                arrayOf<Any>("GenericPath", 16),
            )
    }

    private val activityScenarioRule = ActivityScenarioRule(ComponentActivity::class.java)
    private val benchmarkRule = BenchmarkRule()

    @get:Rule val rule: TestRule = RuleChain.outerRule(benchmarkRule).around(activityScenarioRule)

    private val shape: Shape = shapeFor(shapeName)
    private val shadow: Shadow = Shadow(radius = radius.dp, color = Color.Black)
    private val constructorPainter: InnerShadowPainter = InnerShadowPainter(shape, shadow)

    private var density: Density? = null
    private var graphicsContext: GraphicsContext? = null
    private var layer: GraphicsLayer? = null
    private var warmPainter: InnerShadowPainter? = null
    private var currentPainter: InnerShadowPainter? = null

    // Hoisted so GraphicsLayer.record (which is not inline) does not allocate a capturing lambda
    // per iteration.
    private val drawBlock: DrawScope.() -> Unit = {
        with(requireNotNull(currentPainter)) { draw(DrawSize) }
    }

    @Before
    fun setup() {
        activityScenarioRule.scenario.onActivity { activity ->
            @Suppress("DEPRECATION") activity.overridePendingTransition(0, 0)
            val targetDensity = Density(activity)
            density = targetDensity
            val container = activity.findViewById<ViewGroup>(android.R.id.content)
            val context = GraphicsContext(container)
            graphicsContext = context
            val targetLayer = context.createGraphicsLayer()
            layer = targetLayer
            val shadowContext = ShadowContext()
            val painter = shadowContext.createInnerShadowPainter(shape, shadow)
            warmPainter = painter
            currentPainter = painter
            targetLayer.record(targetDensity, LayoutDirection.Ltr, LayerSize, drawBlock)
        }
    }

    @After
    fun teardown() {
        activityScenarioRule.scenario.onActivity {
            layer?.let { l -> graphicsContext?.releaseGraphicsLayer(l) }
            layer = null
            graphicsContext = null
            density = null
            warmPainter = null
            currentPainter = null
        }
    }

    /**
     * Measures the first draw of an [InnerShadowPainter] created via its public constructor.
     *
     * Because the public constructor does not use a shared [ShadowContext], every draw creates a
     * new renderer and generates a fresh blurred shadow mask bitmap.
     */
    @Test
    fun firstDraw_constructor() {
        val targetLayer = requireNotNull(layer)
        val targetDensity = requireNotNull(density)
        currentPainter = constructorPainter
        benchmarkRule.measureRepeatedOnMainThread {
            targetLayer.record(targetDensity, LayoutDirection.Ltr, LayerSize, drawBlock)
        }
    }

    /** Measures warm redraw reusing the cached shadow mask. */
    @Test
    fun warmRedraw() {
        val targetLayer = requireNotNull(layer)
        val targetDensity = requireNotNull(density)
        currentPainter = requireNotNull(warmPainter)
        benchmarkRule.measureRepeatedOnMainThread {
            targetLayer.record(targetDensity, LayoutDirection.Ltr, LayerSize, drawBlock)
        }
    }

    private fun shapeFor(name: String): Shape =
        when (name) {
            "Rectangle" -> RectangleShape
            "RoundedCorner" -> RoundedCornerShape(CornerRadiusSize)
            "GenericPath" -> GenericTriangleShape
            else -> throw IllegalArgumentException("Unexpected shape: $name")
        }
}

private val GenericTriangleShape =
    object : Shape {
        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density,
        ): Outline {
            val path =
                Path().apply {
                    moveTo(size.width / 2f, 0f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
            return Outline.Generic(path)
        }
    }
