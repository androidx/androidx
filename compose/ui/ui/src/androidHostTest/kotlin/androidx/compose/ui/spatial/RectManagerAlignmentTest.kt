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

package androidx.compose.ui.spatial

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RectManagerAlignmentTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun sizeChange_whenParentReadsBaseline_updatesOnLayoutRectChangedAndRectManager() {
        var size by mutableStateOf(IntSize(200, 60))
        var latestBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                PaddedWrapper(padding = { IntOffset(10, 10) }) {
                    BaselineNode(
                        size = { size },
                        modifier = Modifier.trackBounds("target") { latestBounds = it },
                    )
                }
            }
        }

        assertBounds(composeView, "target", IntRect(15, 15, 215, 75)) { latestBounds }

        rule.runOnIdle { size = IntSize(80, 30) }

        assertBounds(composeView, "target", IntRect(15, 15, 95, 45)) { latestBounds }
    }

    @Test
    fun sizeChangeAndWrapperMove_whenParentReadsBaseline_updatesOnLayoutRectChangedAndRectManager() {
        var size by mutableStateOf(IntSize(200, 60))
        var wrapperOffset by mutableStateOf(IntOffset(5, 5))
        var latestBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { wrapperOffset }) {
                PaddedWrapper(padding = { IntOffset(10, 10) }) {
                    BaselineNode(
                        size = { size },
                        modifier = Modifier.trackBounds("target") { latestBounds = it },
                    )
                }
            }
        }

        assertBounds(composeView, "target", IntRect(15, 15, 215, 75)) { latestBounds }

        rule.runOnIdle {
            size = IntSize(80, 30)
            wrapperOffset = IntOffset(40, 40)
        }

        assertBounds(composeView, "target", IntRect(50, 50, 130, 80)) { latestBounds }
    }

    @Test
    fun positionChangeInsideWrapper_whenParentReadsBaseline_updatesChildAndDescendant() {
        var childOffset by mutableStateOf(IntOffset(0, 0))
        var childSize by mutableStateOf(IntSize(100, 50))
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                PaddedWrapper(padding = { IntOffset(10, 10) }, childOffset = { childOffset }) {
                    BaselineNode(
                        size = { childSize },
                        modifier = Modifier.trackBounds("child") { childBounds = it },
                    ) {
                        FixedSizeLeaf(
                            size = IntSize(20, 10),
                            modifier = Modifier.trackBounds("descendant") { descendantBounds = it },
                        )
                    }
                }
            }
        }

        assertBounds(composeView, "child", IntRect(15, 15, 115, 65)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(15, 15, 35, 25)) { descendantBounds }

        rule.runOnIdle {
            childOffset = IntOffset(30, 20)
            childSize = IntSize(60, 40)
        }

        assertBounds(composeView, "child", IntRect(45, 35, 105, 75)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(45, 35, 65, 45)) { descendantBounds }
    }

    @Test
    fun wrapperPaddingAndChildSizeChange_whenParentReadsBaseline_updatesChildAndDescendant() {
        var wrapperPadding by mutableStateOf(IntOffset(10, 10))
        var childSize by mutableStateOf(IntSize(100, 50))
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                PaddedWrapper(padding = { wrapperPadding }) {
                    BaselineNode(
                        size = { childSize },
                        modifier = Modifier.trackBounds("child") { childBounds = it },
                    ) {
                        FixedSizeLeaf(
                            size = IntSize(20, 10),
                            modifier = Modifier.trackBounds("descendant") { descendantBounds = it },
                        )
                    }
                }
            }
        }

        assertBounds(composeView, "child", IntRect(15, 15, 115, 65)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(15, 15, 35, 25)) { descendantBounds }

        rule.runOnIdle {
            wrapperPadding = IntOffset(25, 30)
            childSize = IntSize(60, 40)
        }

        assertBounds(composeView, "child", IntRect(30, 35, 90, 75)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(30, 35, 50, 45)) { descendantBounds }
    }

    @Test
    fun nestedBaselineQueries_updateAllLevels() {
        var size by mutableStateOf(IntSize(120, 60))
        var innerOffset by mutableIntStateOf(5)
        var leafBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(10, 10) }) {
                BaselineReadingParent(childOffset = { IntOffset(innerOffset, innerOffset) }) {
                    PaddedWrapper(padding = { IntOffset(10, 10) }) {
                        BaselineNode(
                            size = { size },
                            modifier = Modifier.trackBounds("leaf") { leafBounds = it },
                        )
                    }
                }
            }
        }

        assertBounds(composeView, "leaf", IntRect(25, 25, 145, 85)) { leafBounds }

        rule.runOnIdle {
            size = IntSize(50, 20)
            innerOffset = 20
        }

        assertBounds(composeView, "leaf", IntRect(40, 40, 90, 60)) { leafBounds }
    }

    @Test
    fun alignmentLineQueriedInParentLayoutBlock_updatesBoundsOnResize() {
        var size by mutableStateOf(IntSize(120, 60))
        var latestBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            Layout(
                content = {
                    PaddedWrapper(padding = { IntOffset(10, 10) }) {
                        BaselineNode(
                            size = { size },
                            modifier = Modifier.trackBounds("target") { latestBounds = it },
                        )
                    }
                }
            ) { measurables, constraints ->
                val placeables = measurables.map { it.measure(constraints) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    // Read baseline during layout, not measure.
                    placeables.first()[LastBaseline]
                    placeables.forEach { it.place(5, 5) }
                }
            }
        }

        assertBounds(composeView, "target", IntRect(15, 15, 135, 75)) { latestBounds }

        rule.runOnIdle { size = IntSize(40, 20) }

        assertBounds(composeView, "target", IntRect(15, 15, 55, 35)) { latestBounds }
    }

    @Test
    fun alignmentLineQueriedByOwnModifier_updatesChildBoundsOnResize() {
        var size by mutableStateOf(IntSize(120, 60))
        var latestBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            Layout(
                content = {
                    BaselineNode(
                        size = { size },
                        modifier = Modifier.trackBounds("target") { latestBounds = it },
                    )
                },
                modifier =
                    Modifier.layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        // Query alignment line from our own modifier during measure.
                        placeable[LastBaseline]
                        layout(placeable.width + 20, placeable.height + 20) {
                            placeable.place(10, 10)
                        }
                    },
            ) { measurables, constraints ->
                val placeables = measurables.map { it.measure(constraints) }
                layout(placeables.maxOf { it.width }, placeables.maxOf { it.height }) {
                    placeables.forEach { it.place(0, 0) }
                }
            }
        }

        assertBounds(composeView, "target", IntRect(10, 10, 130, 70)) { latestBounds }

        rule.runOnIdle { size = IntSize(50, 25) }

        assertBounds(composeView, "target", IntRect(10, 10, 60, 35)) { latestBounds }
    }

    @Test
    fun unplacedSubtreePlacedDuringAlignmentQuery_doesNotCrashAndPopulatesRectManager() {
        var show by mutableStateOf(false)
        var size by mutableStateOf(IntSize(100, 40))
        var latestBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            if (show) {
                BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                    PaddedWrapper(padding = { IntOffset(10, 10) }) {
                        BaselineNode(
                            size = { size },
                            modifier = Modifier.trackBounds("target") { latestBounds = it },
                        )
                    }
                }
            }
        }

        rule.runOnIdle { show = true }

        assertBounds(composeView, "target", IntRect(15, 15, 115, 55)) { latestBounds }

        rule.runOnIdle { size = IntSize(50, 20) }

        assertBounds(composeView, "target", IntRect(15, 15, 65, 35)) { latestBounds }
    }

    @Test
    fun placeWithLayer_whenParentReadsBaseline_updatesTransformedSubhierarchy() {
        var childOffset by mutableStateOf(IntOffset(0, 0))
        var childSize by mutableStateOf(IntSize(100, 40))
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                PaddedWrapper(
                    padding = { IntOffset(10, 10) },
                    childOffset = { childOffset },
                    layerBlock = {
                        translationX = 12f
                        translationY = 8f
                    },
                ) {
                    BaselineNode(
                        size = { childSize },
                        modifier = Modifier.trackBounds("child") { childBounds = it },
                    ) {
                        FixedSizeLeaf(
                            size = IntSize(20, 10),
                            modifier = Modifier.trackBounds("descendant") { descendantBounds = it },
                        )
                    }
                }
            }
        }

        val childNode = assertBounds(composeView, "child", IntRect(27, 23, 127, 63)) { childBounds }
        val descendantNode =
            assertBounds(composeView, "descendant", IntRect(27, 23, 47, 33)) { descendantBounds }
        rule.runOnIdle {
            assertThat(childNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
            assertThat(descendantNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
        }

        rule.runOnIdle {
            childOffset = IntOffset(30, 20)
            childSize = IntSize(60, 20)
        }

        assertBounds(composeView, "child", IntRect(57, 43, 117, 63)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(57, 43, 77, 53)) { descendantBounds }
        rule.runOnIdle {
            assertThat(childNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
            assertThat(descendantNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
        }
    }

    @Test
    fun ancestorGraphicsLayer_whenParentReadsBaseline_updatesTransformedSubhierarchy() {
        var childOffset by mutableStateOf(IntOffset(0, 0))
        var childSize by mutableStateOf(IntSize(100, 40))
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                PaddedWrapper(
                    padding = { IntOffset(10, 10) },
                    modifier =
                        Modifier.graphicsLayer {
                            translationX = 12f
                            translationY = 8f
                        },
                    childOffset = { childOffset },
                ) {
                    BaselineNode(
                        size = { childSize },
                        modifier = Modifier.trackBounds("child") { childBounds = it },
                    ) {
                        FixedSizeLeaf(
                            size = IntSize(20, 10),
                            modifier = Modifier.trackBounds("descendant") { descendantBounds = it },
                        )
                    }
                }
            }
        }

        val childNode = assertBounds(composeView, "child", IntRect(27, 23, 127, 63)) { childBounds }
        val descendantNode =
            assertBounds(composeView, "descendant", IntRect(27, 23, 47, 33)) { descendantBounds }
        rule.runOnIdle {
            assertThat(childNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
            assertThat(descendantNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
        }

        rule.runOnIdle {
            childOffset = IntOffset(30, 20)
            childSize = IntSize(60, 20)
        }

        assertBounds(composeView, "child", IntRect(57, 43, 117, 63)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(57, 43, 77, 53)) { descendantBounds }
        rule.runOnIdle {
            assertThat(childNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
            assertThat(descendantNode.hasPositionalLayerTransformationsInOffsetFromRoot).isTrue()
        }
    }

    @Test
    fun unchangedGeometry_whenParentRerunsBaselineQuery_doesNotFireSpuriousCallbacks() {
        var trigger by mutableIntStateOf(0)
        var parentMeasureCount = 0
        var wrapperMeasureCount = 0
        var childCallbackCount = 0
        var descendantCallbackCount = 0
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(
                childOffset = { IntOffset(5, 5) },
                onMeasure = {
                    trigger
                    parentMeasureCount++
                },
            ) {
                PaddedWrapper(
                    padding = { IntOffset(10, 10) },
                    onMeasure = {
                        trigger
                        wrapperMeasureCount++
                    },
                ) {
                    BaselineNode(
                        size = { IntSize(100, 50) },
                        modifier =
                            Modifier.trackBounds("child") {
                                childCallbackCount++
                                childBounds = it
                            },
                    ) {
                        FixedSizeLeaf(
                            size = IntSize(20, 10),
                            modifier =
                                Modifier.trackBounds("descendant") {
                                    descendantCallbackCount++
                                    descendantBounds = it
                                },
                        )
                    }
                }
            }
        }

        assertBounds(composeView, "child", IntRect(15, 15, 115, 65)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(15, 15, 35, 25)) { descendantBounds }
        val initialParentMeasures = parentMeasureCount
        val initialWrapperMeasures = wrapperMeasureCount
        assertThat(childCallbackCount).isEqualTo(1)
        assertThat(descendantCallbackCount).isEqualTo(1)

        rule.runOnIdle { trigger++ }

        assertBounds(composeView, "child", IntRect(15, 15, 115, 65)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(15, 15, 35, 25)) { descendantBounds }
        assertThat(parentMeasureCount).isGreaterThan(initialParentMeasures)
        assertThat(wrapperMeasureCount).isGreaterThan(initialWrapperMeasures)
        assertThat(childCallbackCount).isEqualTo(1)
        assertThat(descendantCallbackCount).isEqualTo(1)
    }

    @Test
    fun sizeAndPositionChange_insideLookaheadScope_whenParentReadsBaseline_updatesBounds() {
        var childOffset by mutableStateOf(IntOffset(0, 0))
        var childSize by mutableStateOf(IntSize(100, 50))
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            LookaheadScope {
                BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                    PaddedWrapper(padding = { IntOffset(10, 10) }, childOffset = { childOffset }) {
                        BaselineNode(
                            size = { childSize },
                            modifier = Modifier.trackBounds("child") { childBounds = it },
                        ) {
                            FixedSizeLeaf(
                                size = IntSize(20, 10),
                                modifier =
                                    Modifier.trackBounds("descendant") { descendantBounds = it },
                            )
                        }
                    }
                }
            }
        }

        assertBounds(composeView, "child", IntRect(15, 15, 115, 65)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(15, 15, 35, 25)) { descendantBounds }

        rule.runOnIdle {
            childOffset = IntOffset(30, 20)
            childSize = IntSize(60, 40)
        }

        assertBounds(composeView, "child", IntRect(45, 35, 105, 75)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(45, 35, 65, 45)) { descendantBounds }
    }

    @Test
    fun lookaheadScopeChild_whenAncestorReadsBaseline_updatesBounds() {
        var childOffset by mutableStateOf(IntOffset(0, 0))
        var childSize by mutableStateOf(IntSize(100, 50))
        var childBounds: IntRect? = null
        var descendantBounds: IntRect? = null
        lateinit var composeView: AndroidComposeView

        rule.setContent {
            composeView = LocalView.current as AndroidComposeView
            BaselineReadingParent(childOffset = { IntOffset(5, 5) }) {
                PaddedWrapper(padding = { IntOffset(10, 10) }, childOffset = { childOffset }) {
                    LookaheadScope {
                        BaselineNode(
                            size = { childSize },
                            modifier = Modifier.trackBounds("child") { childBounds = it },
                        ) {
                            FixedSizeLeaf(
                                size = IntSize(20, 10),
                                modifier =
                                    Modifier.trackBounds("descendant") { descendantBounds = it },
                            )
                        }
                    }
                }
            }
        }

        assertBounds(composeView, "child", IntRect(15, 15, 115, 65)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(15, 15, 35, 25)) { descendantBounds }

        rule.runOnIdle {
            childOffset = IntOffset(30, 20)
            childSize = IntSize(60, 40)
        }

        assertBounds(composeView, "child", IntRect(45, 35, 105, 75)) { childBounds }
        assertBounds(composeView, "descendant", IntRect(45, 35, 65, 45)) { descendantBounds }
    }

    private fun Modifier.trackBounds(tag: String, onBounds: (IntRect) -> Unit): Modifier =
        this.testTag(tag).onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) {
            onBounds(it.boundsInRoot)
        }

    private fun assertBounds(
        composeView: AndroidComposeView,
        tag: String,
        expected: IntRect,
        observed: () -> IntRect?,
    ): LayoutNode {
        val layoutNode = rule.onNodeWithTag(tag).fetchSemanticsNode().layoutNode
        rule.runOnIdle {
            composeView.rectManager.dispatchCallbacks()
            assertThat(observed()).isEqualTo(expected)
            assertRectManagerBounds(composeView, layoutNode, expected)
        }
        return layoutNode
    }

    private fun assertRectManagerBounds(
        composeView: AndroidComposeView,
        layoutNode: LayoutNode,
        expected: IntRect,
    ) {
        assertThat(layoutNode.rectInParentDirty).isFalse()
        val rectList = composeView.rectManager.rects
        val index = rectList.indexOf(layoutNode.semanticsId)
        assertThat(index).isNotEqualTo(NotFound)
        var actual: IntRect? = null
        rectList.withRectAt(index) { l, t, r, b -> actual = IntRect(l, t, r, b) }
        assertThat(actual).isEqualTo(expected)
    }

    @Composable
    private fun BaselineReadingParent(
        childOffset: () -> IntOffset,
        onMeasure: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        Layout(content = content) { measurables, constraints ->
            onMeasure()
            val placeables = measurables.map { it.measure(constraints) }
            val baseline = placeables.first()[LastBaseline]
            val lines: Map<AlignmentLine, Int> =
                if (baseline != AlignmentLine.Unspecified) {
                    mapOf(LastBaseline to baseline + childOffset().y)
                } else {
                    emptyMap()
                }
            layout(constraints.maxWidth, constraints.maxHeight, lines) {
                val offset = childOffset()
                placeables.forEach { it.place(offset.x, offset.y) }
            }
        }
    }

    @Composable
    private fun PaddedWrapper(
        padding: () -> IntOffset,
        modifier: Modifier = Modifier,
        childOffset: () -> IntOffset = { IntOffset.Zero },
        layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
        onMeasure: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        Layout(
            content = content,
            modifier =
                modifier.layout { measurable, constraints ->
                    val pad = padding()
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width + pad.x * 2, placeable.height + pad.y * 2) {
                        placeable.place(pad.x, pad.y)
                    }
                },
        ) { measurables, constraints ->
            onMeasure()
            val placeables = measurables.map { it.measure(constraints) }
            val offset = childOffset()
            layout(
                placeables.maxOf { it.width } + offset.x,
                placeables.maxOf { it.height } + offset.y,
            ) {
                placeables.forEach {
                    if (layerBlock != null) {
                        it.placeWithLayer(offset.x, offset.y, layerBlock = layerBlock)
                    } else {
                        it.place(offset.x, offset.y)
                    }
                }
            }
        }
    }

    @Composable
    private fun BaselineNode(
        size: () -> IntSize,
        modifier: Modifier = Modifier,
        content: @Composable () -> Unit = {},
    ) {
        Layout(
            content = content,
            modifier =
                modifier.layout { measurable, _ ->
                    val s = size()
                    val placeable = measurable.measure(Constraints.fixed(s.width, s.height))
                    val lines: Map<AlignmentLine, Int> = mapOf(LastBaseline to s.height - 4)
                    layout(s.width, s.height, lines) { placeable.place(0, 0) }
                },
        ) { measurables, constraints ->
            val placeables = measurables.map {
                it.measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach { it.place(0, 0) }
            }
        }
    }

    @Composable
    private fun FixedSizeLeaf(size: IntSize, modifier: Modifier = Modifier) {
        Layout(content = {}, modifier = modifier) { _, _ -> layout(size.width, size.height) {} }
    }
}
