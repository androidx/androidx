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

package androidx.compose.ui.benchmark.graphics.vector

import android.content.res.Resources
import androidx.benchmark.junit4.BenchmarkRule
import androidx.benchmark.junit4.measureRepeated
import androidx.compose.ui.benchmark.R
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Benchmarks uncached XML VectorDrawable resource parsing via
 * [ImageVector.Companion.vectorResource].
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class XmlVectorParserBenchmark {

    @get:Rule val benchmarkRule = BenchmarkRule()

    private lateinit var res: Resources
    private lateinit var theme: Resources.Theme

    @Before
    fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        res = context.resources
        theme = context.theme
    }

    /** Simple 1-path Material icon with root tint. */
    @Test
    fun parseSimpleVector() {
        benchmarkRule.measureRepeated {
            ImageVector.vectorResource(theme, res, R.drawable.ic_benchmark_vector_simple)
        }
    }

    /** Medium vector (`ic_hourglass`: 7 groups, 1 clip-path, 3 cubic-curve paths). */
    @Test
    fun parseMediumVector() {
        benchmarkRule.measureRepeated {
            ImageVector.vectorResource(theme, res, R.drawable.ic_hourglass)
        }
    }

    /** Complex illustration (4 groups, 32 paths with fills, strokes, alphas, and fillType). */
    @Test
    fun parseComplexVector() {
        benchmarkRule.measureRepeated {
            ImageVector.vectorResource(theme, res, R.drawable.ic_benchmark_vector_complex)
        }
    }
}
