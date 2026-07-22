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

import androidx.benchmark.BlackHole
import androidx.benchmark.junit4.BenchmarkRule
import androidx.benchmark.junit4.measureRepeated
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Benchmarks platform shader instantiation (`ShaderBrush.createShader`) with 16 color stops for
 * linear, radial, and sweep gradients.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class BrushShaderCreationBenchmark {
    @get:Rule val benchmarkRule = BenchmarkRule()

    private val colors =
        List(StopCount) { i ->
            val t = i / (StopCount - 1).toFloat()
            Color(red = t, green = 1f - t, blue = 0.5f, alpha = 1f)
        }
    private val linear = Brush.linearGradient(colors) as ShaderBrush
    private val radial = Brush.radialGradient(colors) as ShaderBrush
    private val sweep = Brush.sweepGradient(colors) as ShaderBrush

    /** Measures instantiating a platform `LinearGradient` shader via [ShaderBrush.createShader]. */
    @Test
    fun createShaderLinear() {
        benchmarkRule.measureRepeated { BlackHole.consume(linear.createShader(ShaderSize)) }
    }

    /** Measures instantiating a platform `RadialGradient` shader via [ShaderBrush.createShader]. */
    @Test
    fun createShaderRadial() {
        benchmarkRule.measureRepeated { BlackHole.consume(radial.createShader(ShaderSize)) }
    }

    /** Measures instantiating a platform `SweepGradient` shader via [ShaderBrush.createShader]. */
    @Test
    fun createShaderSweep() {
        benchmarkRule.measureRepeated { BlackHole.consume(sweep.createShader(ShaderSize)) }
    }
}

private const val StopCount = 16
private val ShaderSize: Size
    get() = Size(512f, 512f)
