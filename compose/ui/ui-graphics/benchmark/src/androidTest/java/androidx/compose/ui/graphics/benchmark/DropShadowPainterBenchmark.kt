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
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
 * Measures [DropShadowPainter] recording cost inside a [GraphicsLayer] across shapes and blur
 * radii:
 * - [firstDraw_constructor]: Uncached painter created via the public constructor (pays renderer and
 *   blur bitmap creation on every draw).
 * - [warmRedraw]: Warm redraw reusing the cached shadow bitmap from a shared [ShadowContext].
 */
@LargeTest
@RunWith(Parameterized::class)
class DropShadowPainterBenchmark(private val shapeName: String, private val radius: Int) {
    companion object {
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
    private val shadow: Shadow = Shadow(radius = radius.dp, color = ShadowColor)
    private val constructorPainter: DropShadowPainter = DropShadowPainter(shape, shadow)

    private var density: Density? = null
    private var graphicsContext: GraphicsContext? = null
    private var layer: GraphicsLayer? = null
    private var warmPainter: DropShadowPainter? = null
    private var currentPainter: DropShadowPainter? = null

    // Hoisted so GraphicsLayer.record (which is not inline) does not allocate a capturing lambda
    // per iteration.
    private val drawBlock: DrawScope.() -> Unit = {
        with(requireNotNull(currentPainter)) { draw(DrawSize) }
    }

    @Before
    fun setup() {
        activityScenarioRule.scenario.onActivity { activity ->
            // Disable launch animation to ensure deterministic benchmark measurements.
            @Suppress("DEPRECATION") activity.overridePendingTransition(0, 0)
            val targetDensity = Density(activity)
            density = targetDensity
            val container = activity.findViewById<ViewGroup>(android.R.id.content)
            val context = GraphicsContext(container)
            graphicsContext = context
            val targetLayer = context.createGraphicsLayer()
            layer = targetLayer
            val shadowContext = ShadowContext()
            val painter = shadowContext.createDropShadowPainter(shape, shadow)
            warmPainter = painter
            currentPainter = painter
            targetLayer.record(targetDensity, LayoutDirection.Ltr, LayerSize, drawBlock)
        }
    }

    @After
    fun teardown() {
        activityScenarioRule.scenario.onActivity {
            layer?.let { graphicsContext?.releaseGraphicsLayer(it) }
            layer = null
            graphicsContext = null
            density = null
            warmPainter = null
            currentPainter = null
        }
    }

    /**
     * Uncached painter created via the public constructor. Every draw creates a new renderer and
     * regenerates the blur bitmap because the constructor does not share a [ShadowContext].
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

    /** Warm redraw reusing the cached shadow bitmap. */
    @Test
    fun warmRedraw() {
        val targetLayer = requireNotNull(layer)
        val targetDensity = requireNotNull(density)
        currentPainter = requireNotNull(warmPainter)
        benchmarkRule.measureRepeatedOnMainThread {
            targetLayer.record(targetDensity, LayoutDirection.Ltr, LayerSize, drawBlock)
        }
    }
}

private fun shapeFor(name: String): Shape =
    when (name) {
        "Rectangle" -> RectangleShape
        "RoundedCorner" -> RoundedCornerShape(CornerRadius)
        "GenericPath" -> GenericTriangleShape
        else -> throw IllegalArgumentException("Unexpected shape: $name")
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

private val LayerSize
    get() = IntSize(300, 200)
private val DrawSize
    get() = Size(300f, 200f)
private val CornerRadius
    get() = 16.dp
private val ShadowColor
    get() = Color.Black
