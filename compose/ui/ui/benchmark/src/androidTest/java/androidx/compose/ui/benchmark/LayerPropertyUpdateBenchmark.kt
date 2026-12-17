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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.testutils.LayeredComposeTestCase
import androidx.compose.testutils.ToggleableTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.doFramesUntilNoChangesPending
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures snapshot apply + draw cost when a state variable is read inside [Modifier.graphicsLayer]
 * property-setter lambdas (`translationX`, `alpha`) vs. inside [Modifier.drawBehind], comparing the
 * layer-property update fast path against display-list re-recording without recomposition.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class LayerPropertyUpdateBenchmark {
    @get:Rule val rule = ComposeBenchmarkRule()

    @Test
    fun drawLayerPropertyUpdate() {
        benchmarkApplyAndDraw {
            LayerVsDrawUpdateTestCase(childCount = SceneChildCount, updateDrawContent = false)
        }
    }

    @Test
    fun drawContentUpdate() {
        benchmarkApplyAndDraw {
            LayerVsDrawUpdateTestCase(childCount = SceneChildCount, updateDrawContent = true)
        }
    }

    private fun benchmarkApplyAndDraw(caseFactory: () -> LayerVsDrawUpdateTestCase) {
        rule.runBenchmarkFor(caseFactory) {
            rule.runOnUiThread { doFramesUntilNoChangesPending() }
            rule.measureRepeatedOnUiThread {
                runWithMeasurementDisabled {
                    getTestCase().toggleState()
                    drawPrepare()
                }
                // Keep Snapshot.sendApplyNotifications() inside the timed block so
                // onCommitAffectingLayerParams (updateLayerParameters) is measured.
                Snapshot.sendApplyNotifications()
                draw()
                runWithMeasurementDisabled { drawFinish() }
            }
        }
    }
}

/**
 * A container [Box] with [childCount] child [Box]es where [fraction] is read either inside each
 * child's [Modifier.drawBehind] block ([updateDrawContent] = true) or only inside its
 * [Modifier.graphicsLayer] block ([updateDrawContent] = false).
 */
private class LayerVsDrawUpdateTestCase(
    private val childCount: Int,
    private val updateDrawContent: Boolean,
) : LayeredComposeTestCase(), ToggleableTestCase {
    private var fraction by mutableFloatStateOf(0f)

    @Composable
    override fun MeasuredContent() {
        Box(Modifier.size(ContainerSize)) {
            repeat(childCount) { index ->
                val color = ChildColors[index % ChildColors.size]
                val modifier =
                    if (updateDrawContent) {
                        Modifier.size(ChildSize).drawBehind {
                            drawRect(color, size = size * (0.5f + fraction / 2))
                        }
                    } else {
                        Modifier.size(ChildSize)
                            .graphicsLayer {
                                translationX = fraction * 100f
                                alpha = 0.5f + fraction / 2
                            }
                            .background(color)
                    }
                Box(modifier)
            }
        }
    }

    override fun toggleState() {
        fraction = if (fraction == 0f) 1f else 0f
    }
}

private const val SceneChildCount = 8
private val ContainerSize
    get() = 300.dp
private val ChildSize
    get() = 64.dp

private val ChildColors =
    listOf(
        Color.Red,
        Color.Green,
        Color.Blue,
        Color.Yellow,
        Color.Cyan,
        Color.Magenta,
        Color.Gray,
        Color.LightGray,
    )
