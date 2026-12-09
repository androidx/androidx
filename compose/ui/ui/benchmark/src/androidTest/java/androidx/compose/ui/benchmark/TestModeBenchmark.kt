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

import androidx.benchmark.BlackHole
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.testutils.LayeredComposeTestCase
import androidx.compose.testutils.ToggleableTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.benchmark.benchmarkFirstCompose
import androidx.compose.testutils.benchmark.toggleStateBenchmarkRecompose
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.TestMode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class TestModeBenchmark {
    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    @Test
    fun isInTestMode_recompose() {
        benchmarkRule.toggleStateBenchmarkRecompose({ IsInTestModeTestCase() })
    }

    @Test
    fun isInTestMode_nodes_compose() {
        benchmarkRule.benchmarkFirstCompose { IsInTestModeNodesTestCase() }
    }
}

private const val ReadCount = 100
private const val NodeCount = 100

/** Recomposes a scope that reads [TestMode.isInTestMode] [ReadCount] times on every toggle. */
private class IsInTestModeTestCase : LayeredComposeTestCase(), ToggleableTestCase {
    private var state: MutableIntState? = null

    @Composable
    override fun MeasuredContent() {
        val counter = remember { mutableIntStateOf(0) }
        state = counter
        // Read the state, so that toggling it recomposes this scope.
        BlackHole.consume(counter.intValue)
        var result = false
        repeat(ReadCount) { result = result xor TestMode.isInTestMode() }
        BlackHole.consume(result)
    }

    override fun toggleState() {
        state!!.intValue++
    }
}

/**
 * Composes [NodeCount] nodes that each read [TestMode.isInTestMode] once, when they are attached.
 */
private class IsInTestModeNodesTestCase : LayeredComposeTestCase() {
    @Composable
    override fun MeasuredContent() {
        Box { repeat(NodeCount) { Box(IsInTestModeReadElement) } }
    }
}

private object IsInTestModeReadElement : ModifierNodeElement<IsInTestModeReadNode>() {
    override fun create() = IsInTestModeReadNode()

    override fun update(node: IsInTestModeReadNode) {}

    override fun hashCode(): Int = 0

    override fun equals(other: Any?): Boolean = other === this
}

private class IsInTestModeReadNode : Modifier.Node() {
    override fun onAttach() {
        BlackHole.consume(TestMode.isInTestMode(this))
    }
}
