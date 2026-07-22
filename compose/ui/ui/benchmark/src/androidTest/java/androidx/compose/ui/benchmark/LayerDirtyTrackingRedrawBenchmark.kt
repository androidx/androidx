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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.ComposeTestCase
import androidx.compose.testutils.ToggleableTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.benchmark.toggleStateBenchmarkDraw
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
 * Compares redraw cost when 1 out of [ItemCount] items changes color between:
 * - [withGraphicsLayers_oneItemChanged]: Each item has its own `Modifier.graphicsLayer()`, so
 *   snapshot observation only invalidates and re-records the single changed item's layer while
 *   reusing the remaining clean sibling layers (`O(1)` redraw).
 * - [withoutGraphicsLayers_oneItemChanged]: Items do not have their own `Modifier.graphicsLayer()`
 *   and share the root layer, so changing 1 item invalidates the shared layer and traverses/redraws
 *   all [ItemCount] items (`O(N)` redraw).
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class LayerDirtyTrackingRedrawBenchmark {

    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    @Test
    fun withGraphicsLayers_oneItemChanged() {
        benchmarkRule.toggleStateBenchmarkDraw(
            caseFactory = { DirtyTrackingTestCase(count = ItemCount, useGraphicsLayers = true) },
            toggleCausesRecompose = false,
        )
    }

    @Test
    fun withoutGraphicsLayers_oneItemChanged() {
        benchmarkRule.toggleStateBenchmarkDraw(
            caseFactory = { DirtyTrackingTestCase(count = ItemCount, useGraphicsLayers = false) },
            toggleCausesRecompose = false,
        )
    }
}

private const val ItemCount = 100

/**
 * [count] fixed-size [Box]es in a grid, where the first item reads [firstItemColor] inside
 * [Modifier.drawBehind] and the remaining items draw [UnchangedColor]. When [useGraphicsLayers] is
 * `true`, each item is isolated in its own `Modifier.graphicsLayer()`. [toggleState] flips
 * [firstItemColor].
 */
private class DirtyTrackingTestCase(
    private val count: Int,
    private val useGraphicsLayers: Boolean,
) : ComposeTestCase, ToggleableTestCase {

    private var firstItemColor by mutableStateOf(UnchangedColor)

    @Composable
    override fun Content() {
        Column {
            repeat(count / ItemsPerRow) { row ->
                Row {
                    repeat(ItemsPerRow) { column ->
                        val index = row * ItemsPerRow + column
                        val layerModifier =
                            if (useGraphicsLayers) Modifier.graphicsLayer() else Modifier
                        Box(
                            Modifier.size(ItemSize).then(layerModifier).drawBehind {
                                drawRect(if (index == 0) firstItemColor else UnchangedColor)
                            }
                        )
                    }
                }
            }
        }
    }

    override fun toggleState() {
        firstItemColor = if (firstItemColor == UnchangedColor) ChangedColor else UnchangedColor
    }
}

private const val ItemsPerRow = 10
private val ItemSize
    get() = 8.dp
private val UnchangedColor
    get() = Color.Blue
private val ChangedColor
    get() = Color.Red
