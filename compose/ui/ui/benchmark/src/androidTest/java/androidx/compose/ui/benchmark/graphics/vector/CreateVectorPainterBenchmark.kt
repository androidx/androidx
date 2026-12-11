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

package androidx.compose.ui.benchmark.graphics.vector

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.ComposeTestCase
import androidx.compose.testutils.ToggleableTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.benchmark.toggleStateBenchmarkComposeMeasureLayoutDraw
import androidx.compose.testutils.benchmark.toggleStateBenchmarkDraw
import androidx.compose.testutils.benchmark.toggleStateBenchmarkRecompose
import androidx.compose.ui.Modifier
import androidx.compose.ui.benchmark.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class CreateVectorPainterBenchmark {

    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    @Test
    fun recreateContent() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { RecreateVectorPainterTestCase() },
            assertOneRecomposition = false,
        )
    }

    @Test
    fun renderVectorWithDifferentSizes() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { ResizeVectorPainter() },
            assertOneRecomposition = false,
        )
    }

    @Test
    fun recreateRepeatedSameVectorPainterRecompose() {
        benchmarkRule.toggleStateBenchmarkRecompose({
            RepeatedSameVectorPainterTestCase(count = 50)
        })
    }

    @Test
    fun recreateDistinctVectorPaintersRecompose() {
        benchmarkRule.toggleStateBenchmarkRecompose({ DistinctVectorPaintersTestCase(count = 42) })
    }

    @Test
    fun recreateRepeatedSameVectorPainterDraw() {
        benchmarkRule.toggleStateBenchmarkComposeMeasureLayoutDraw(
            { RepeatedSameVectorPainterTestCase(count = 50) },
            invalidateLayoutCache = false,
        )
    }
}

private class RecreateVectorPainterTestCase : ComposeTestCase, ToggleableTestCase {

    private var alpha by mutableStateOf(1f)

    @Composable
    override fun Content() {
        Column {
            Box(modifier = Modifier.wrapContentSize()) {
                Image(
                    painter = painterResource(R.drawable.ic_hourglass),
                    contentDescription = null,
                    modifier = Modifier.size(200.dp),
                    alpha = alpha,
                )
            }
        }
    }

    override fun toggleState() {
        if (alpha == 1.0f) {
            alpha = 0.5f
        } else {
            alpha = 1.0f
        }
    }
}

private class ResizeVectorPainter : ComposeTestCase, ToggleableTestCase {

    private var alpha by mutableStateOf(1f)

    @Composable
    override fun Content() {
        Column {
            Box(modifier = Modifier.wrapContentSize()) {
                Image(
                    painter = painterResource(R.drawable.ic_hourglass),
                    contentDescription = null,
                    modifier = Modifier.size(100.dp),
                    alpha = alpha,
                )
            }

            Box(modifier = Modifier.wrapContentSize()) {
                Image(
                    painter = painterResource(R.drawable.ic_hourglass),
                    contentDescription = null,
                    modifier = Modifier.size(200.dp),
                    alpha = alpha,
                )
            }
        }
    }

    override fun toggleState() {
        if (alpha == 1.0f) {
            alpha = 0.5f
        } else {
            alpha = 1.0f
        }
    }
}

private class RepeatedSameVectorPainterTestCase(private val count: Int) :
    ComposeTestCase, ToggleableTestCase {

    private var generation by mutableIntStateOf(0)
    private val icon = createBenchmarkIcon("shared_icon", 0)

    @Composable
    override fun Content() {
        Box {
            // Keep one instance alive outside key() so the shared DrawCache stays strongly
            // reachable across GC passes between benchmark iterations.
            Image(
                painter = rememberVectorPainter(icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            key(generation) {
                repeat(count) {
                    Image(
                        painter = rememberVectorPainter(icon),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }

    override fun toggleState() {
        generation++
    }
}

private class DistinctVectorPaintersTestCase(count: Int) : ComposeTestCase, ToggleableTestCase {

    private var generation by mutableIntStateOf(0)
    private val icons = List(count) { index -> createBenchmarkIcon("icon_$index", index) }

    @Composable
    override fun Content() {
        Box {
            key(generation) {
                icons.fastForEach { icon ->
                    Image(
                        painter = rememberVectorPainter(icon),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }

    override fun toggleState() {
        generation++
    }
}

private fun createBenchmarkIcon(name: String, seed: Int): ImageVector {
    val offset = (seed % 5).toFloat()
    return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        .addPath(
            // Transparent bounding box path (present in many Material vector drawables)
            pathData =
                PathData {
                    moveTo(0f, 0f)
                    horizontalLineTo(24f)
                    verticalLineTo(24f)
                    horizontalLineTo(0f)
                    close()
                }
        )
        .addGroup(name = "${name}_group")
        .addPath(
            fill = SolidColor(Color.Black),
            pathData =
                PathData {
                    moveTo(12f, 2f + offset)
                    lineTo(15.09f, 8.26f)
                    lineTo(22f, 9.27f)
                    lineTo(17f, 14.14f)
                    lineTo(18.18f, 21.02f)
                    lineTo(12f, 17.77f)
                    lineTo(5.82f, 21.02f)
                    lineTo(7f, 14.14f)
                    lineTo(2f, 9.27f)
                    lineTo(8.91f, 8.26f)
                    close()
                },
        )
        .clearGroup()
        .build()
}
