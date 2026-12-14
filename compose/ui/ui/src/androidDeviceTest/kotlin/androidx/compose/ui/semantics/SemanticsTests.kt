/*
 * Copyright 2019 The Android Open Source Project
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

@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package androidx.compose.ui.semantics

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentRecomposeScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.MutableRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.interactionBarrier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ValueElement
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertValueEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.zIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.max
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
@OptIn(
    ExperimentalComposeUiApi::class,
    androidx.compose.ui.platform.ExperimentalComposeUiHostApi::class,
)
class SemanticsTests {
    private val TestTag = "semantics-test-tag"

    @get:Rule val rule = createComposeRule()

    @Before
    fun before() {
        isDebugInspectorInfoEnabled = true
    }

    @After
    fun after() {
        isDebugInspectorInfoEnabled = false
    }

    @Test
    fun unchangedSemanticsDoesNotCauseRelayout() {
        val layoutCounter = Counter(0)
        val recomposeForcer = mutableStateOf(0)
        rule.setContent {
            recomposeForcer.value
            CountingLayout(Modifier.semantics { contentDescription = "label" }, layoutCounter)
        }

        rule.runOnIdle { assertEquals(1, layoutCounter.count) }

        rule.runOnIdle { recomposeForcer.value++ }

        rule.runOnIdle { assertEquals(1, layoutCounter.count) }
    }

    @Test
    fun paneTitleProperty_unmergedConfig() {
        val paneTitleString = "test PaneTitle string"

        rule.setContent {
            Surface { Box(Modifier.testTag(TestTag).semantics { paneTitle = paneTitleString }) {} }
        }

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("unmerged paneTitle property") {
                    it.unmergedConfig.getOrNull(SemanticsProperties.PaneTitle) == paneTitleString
                }
            )

        rule
            .onNodeWithTag(TestTag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, paneTitleString))
    }

    @Test
    fun paneTitleProperty_mergingThrows() {
        rule.setContent {
            Surface(Modifier.clickable {}.testTag(TestTag)) {
                Box(Modifier.semantics { paneTitle = "test PaneTitle string" }) {}
            }
        }

        try {
            rule.onNodeWithTag(TestTag).fetchSemanticsNode().config
            org.junit.Assert.fail("Expected IllegalStateException when merging PaneTitle")
        } catch (e: IllegalStateException) {
            assertThat(e.message)
                .isEqualTo(
                    "merge function called on unmergeable property PaneTitle. " +
                        "A pane should not be a descendant of a node that merges descendant " +
                        "semantics, such as a clickable."
                )
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun testSemanticsCalculatedOncePerComposition() {
        var recomposeScope: RecomposeScope? = null
        var count = 0
        fun Modifier.count() = semantics { count++ }
        rule.setContent {
            recomposeScope = currentRecomposeScope
            Box(modifier = Modifier.count().count().count())
        }
        rule.runOnIdle {
            // with autofill on, semantics is eagerly evaluated
            assertThat(count).isEqualTo(3)
            count = 0
            recomposeScope!!.invalidate()
        }
        rule.runOnIdle {
            // with autofill on, semantics is eagerly evaluated
            assertThat(count).isEqualTo(3)
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun isContainerProperty_unmergedConfig() {
        rule.setContent {
            // Non-clickable Material surfaces use `isContainer` to maintain desired default
            // behaviour in a non-clickable Surface for now. See aosp/1660323 for more details.
            // TODO(mnuzen): This behavior should be reverted after b/347038246 is resolved.
            Surface(Modifier.testTag(TestTag)) {
                Text("Hello World", modifier = Modifier.padding(8.dp))
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("unmerged container property") {
                    it.unmergedConfig.getOrNull(SemanticsProperties.IsContainer) == true
                }
            )

        rule
            .onNodeWithTag(TestTag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.IsContainer, true))
    }

    @Test
    fun isTraversalGroupProperty_unmergedConfig() {
        rule.setContent {
            Surface(Modifier.testTag(TestTag).semantics { isTraversalGroup = true }) {
                Text("Hello World", modifier = Modifier.padding(8.dp))
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("unmerged traversalGroup property") {
                    it.unmergedConfig.getOrNull(SemanticsProperties.IsTraversalGroup) == true
                }
            )

        rule
            .onNodeWithTag(TestTag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true))
    }

    @Test
    fun traversalIndexProperty_unmergedConfig() {
        rule.setContent {
            Box(Modifier.semantics { traversalIndex = 0f }.testTag(TestTag)) {
                Text("Hello World", modifier = Modifier.padding(8.dp))
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("unmerged traversalIndex property") {
                    // Using unmerged config here since `traversalIndex` doesn't depend on `config`
                    it.unmergedConfig.getOrNull(SemanticsProperties.TraversalIndex) == 0f
                }
            )
        rule
            .onNodeWithTag(TestTag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, 0f))
    }

    @Test
    fun traversalIndexPropertyNull() {
        rule.setContent {
            Box(Modifier.testTag(TestTag)) {
                Text("Hello World", modifier = Modifier.padding(8.dp))
            }
        }

        // If traversalIndex is not explicitly set, the default value is zero, but
        // only considered so when sorting in the DelegateCompat file
        rule.onNodeWithTag(TestTag).assertDoesNotHaveProperty(SemanticsProperties.TraversalIndex)
    }

    @Test
    @Suppress("DEPRECATION")
    fun isContainerPropertyDeprecated() {
        rule.setContent {
            Box(Modifier.testTag(TestTag).semantics { isContainer = true }) {
                Text("Hello World", modifier = Modifier.padding(8.dp))
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("container property") {
                    it.unmergedConfig.getOrNull(SemanticsProperties.IsContainer) == true
                }
            )
        rule
            .onNodeWithTag(TestTag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.IsContainer, true))
    }

    @Test
    fun contentTypeProperty() {
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics { contentType = ContentType.Username }
            ) {}
        }

        rule
            .onNodeWithTag(TestTag, useUnmergedTree = true)
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Username)
            )

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Username)
            )
    }

    @Test
    fun contentDataTypeProperty() {
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics { contentDataType = ContentDataType.Text }
            ) {}
        }

        rule
            .onNodeWithTag(TestTag, useUnmergedTree = true)
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDataType,
                    ContentDataType.Text,
                )
            )

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDataType,
                    ContentDataType.Text,
                )
            )
    }

    // FillableData.createFromText() returns null on SDK versions lower than
    // Oreo (API 26) because Autofill APIs were introduced in API 26.
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun fillableDataProperty() {
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics {
                    FillableData.createFromText("foo")?.let { fillableData = it }
                }
            ) {}
        }

        rule
            .onNodeWithTag(TestTag, useUnmergedTree = true)
            .assert(
                SemanticsMatcher("fillableData") {
                    it.config.getOrNull(SemanticsProperties.FillableData)?.textValue == "foo"
                }
            )

        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("fillableData") {
                    it.config.getOrNull(SemanticsProperties.FillableData)?.textValue == "foo"
                }
            )
    }

    // FillableData.createFromText() returns null on SDK versions lower than
    // Oreo (API 26) because Autofill APIs were introduced in API 26.
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun onFillDataAction() {
        val actionLabel = "fill"
        var receivedData: FillableData? = null
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics {
                    onFillData(
                        label = actionLabel,
                        action = {
                            receivedData = it
                            true
                        },
                    )
                }
            ) {}
        }

        val fillableData = FillableData.createFromText("foo")
        rule.onNodeWithTag(TestTag).performSemanticsAction(SemanticsActions.OnFillData) {
            val _ = fillableData?.let { data -> it(data) }
        }

        assertThat(receivedData?.textValue).isEqualTo("foo")
        fillableData?.let { data ->
            val fillMatcher =
                SemanticsMatcher("fill") { node ->
                    // Assert that the SemanticsAction.OnFillData exists,
                    node.config.getOrNull(SemanticsActions.OnFillData)?.let { action ->
                        // has the correct label and,
                        action.label == actionLabel
                        // when invoked with the provided data, the action returns true.
                        && action.action?.invoke(data) == true
                    } ?: false
                }

            rule.onNodeWithTag(TestTag, useUnmergedTree = true).assert(fillMatcher)
            rule.onNodeWithTag(TestTag).assert(fillMatcher)
        }
    }

    @Test
    fun depthFirstPropertyConcat() {
        val root = "root"
        val child1 = "child1"
        val grandchild1 = "grandchild1"
        val grandchild2 = "grandchild2"
        val child2 = "grandchild2"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics(mergeDescendants = true) { testProperty = root }
            ) {
                SimpleTestLayout(Modifier.semantics { testProperty = child1 }) {
                    SimpleTestLayout(Modifier.semantics { testProperty = grandchild1 }) {}
                    SimpleTestLayout(Modifier.semantics { testProperty = grandchild2 }) {}
                }
                SimpleTestLayout(Modifier.semantics { testProperty = child2 }) {}
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assertTestPropertyEquals("$root, $child1, $grandchild1, $grandchild2, $child2")
    }

    @Test
    fun nestedMergedSubtree() {
        val tag1 = "tag1"
        val tag2 = "tag2"
        val label1 = "foo"
        val label2 = "bar"
        rule.setContent {
            SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(tag1)) {
                SimpleTestLayout(Modifier.semantics { testProperty = label1 }) {}
                SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(tag2)) {
                    SimpleTestLayout(Modifier.semantics { testProperty = label2 }) {}
                }
            }
        }

        rule.onNodeWithTag(tag1).assertTestPropertyEquals(label1)
        rule.onNodeWithTag(tag2).assertTestPropertyEquals(label2)
    }

    @Test
    fun nestedMergedSubtree_includeAllMergeableChildren() {
        val tag1 = "tag1"
        val tag2 = "tag2"
        val label1 = "foo"
        val label2 = "bar"
        val label3 = "hi"
        rule.setContent {
            SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(tag1)) {
                SimpleTestLayout(Modifier.semantics { testProperty = label1 }) {}
                SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(tag2)) {
                    SimpleTestLayout(Modifier.semantics { testProperty = label2 }) {}
                }
                SimpleTestLayout(Modifier.semantics { testProperty = label3 }) {}
            }
        }

        rule.onNodeWithTag(tag1).assertTestPropertyEquals("$label1, $label3")
        rule.onNodeWithTag(tag2).assertTestPropertyEquals(label2)
    }

    @Test
    fun clearAndSetSemantics() {
        val tag1 = "tag1"
        val tag2 = "tag2"
        val label1 = "foo"
        val label2 = "hidden"
        val label3 = "baz"
        rule.setContent {
            SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(tag1)) {
                SimpleTestLayout(Modifier.semantics { testProperty = label1 }) {}
                SimpleTestLayout(Modifier.clearAndSetSemantics {}) {
                    SimpleTestLayout(Modifier.semantics { testProperty = label2 }) {}
                }
                SimpleTestLayout(Modifier.clearAndSetSemantics { testProperty = label3 }) {
                    SimpleTestLayout(Modifier.semantics { testProperty = label2 }) {}
                }
                SimpleTestLayout(
                    Modifier.semantics(mergeDescendants = true) {}
                        .testTag(tag2)
                        .clearAndSetSemantics { text = AnnotatedString(label1) }
                ) {
                    SimpleTestLayout(Modifier.semantics { text = AnnotatedString(label2) }) {}
                }
            }
        }

        rule.onNodeWithTag(tag1).assertTestPropertyEquals("$label1, $label3")
        rule.onNodeWithTag(tag2).assertTextEquals(label1)
    }

    @Test
    fun clearAndSetSemantics_unmergedTree() {
        val tag1 = "tag1"
        val label1 = "foo"
        val label2 = "hidden"
        val label4 = "bar"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(tag1).clearAndSetSemantics { testProperty = label4 }
            ) {
                SimpleTestLayout(Modifier.semantics(true) { testProperty = label1 }) {
                    SimpleTestLayout(Modifier.semantics { testProperty = label2 }) {}
                }
            }
        }

        rule.onNodeWithTag(tag1).assertTestPropertyEquals(label4)
    }

    @Test
    fun clearAndSetSemanticsSameLayoutNode() {
        val tag1 = "tag1"
        val tag2 = "tag2"
        val label1 = "foo"
        val label2 = "hidden"
        val label3 = "baz"
        rule.setContent {
            SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(tag1)) {
                SimpleTestLayout(
                    Modifier.clearAndSetSemantics { testProperty = label1 }
                        .semantics { text = AnnotatedString(label2) }
                ) {}
                SimpleTestLayout(
                    Modifier.semantics { testProperty = label3 }
                        .clearAndSetSemantics { text = AnnotatedString(label3) }
                ) {}
            }
            SimpleTestLayout(
                Modifier.testTag(tag2)
                    .semantics { testProperty = label1 }
                    .clearAndSetSemantics {}
                    .semantics { text = AnnotatedString(label1) }
            ) {}
        }

        rule.onNodeWithTag(tag1).assertTestPropertyEquals("$label1, $label3")
        rule.onNodeWithTag(tag1).assertTextEquals(label3)
        rule.onNodeWithTag(tag2).assertTestPropertyEquals(label1)
        rule.onNodeWithTag(tag2).assertDoesNotHaveProperty(SemanticsProperties.Text)
    }

    @Test
    fun clearAndSetSemantics_children() {
        rule.setContent {
            Column(Modifier.testTag("tag").semantics(true) {}.clearAndSetSemantics {}) {
                val size = Modifier.size(100.dp)
                Box(size.semantics { contentDescription = "box 1" })
                Box(size.clearAndSetSemantics { contentDescription = "box 2" }) {}
                Box(size.semantics(true) { contentDescription = "box 3" })
            }
        }

        val allChildren = rule.onNodeWithTag("tag", true).fetchSemanticsNode().children
        val children = mutableListOf<SemanticsNode>()
        rule.onNodeWithTag("tag", true).fetchSemanticsNode().collectAccessibilityChildren(children)

        assertTrue(children.isEmpty())
        assertTrue(allChildren.size == 3)

        val allChildrenMerged = rule.onNodeWithTag("tag").fetchSemanticsNode().children
        val childrenMerged = mutableListOf<SemanticsNode>()
        rule.onNodeWithTag("tag").fetchSemanticsNode().collectAccessibilityChildren(childrenMerged)

        assertTrue(childrenMerged.isEmpty())
        assertTrue(allChildrenMerged.isEmpty())
    }

    @Test
    fun higherUpSemanticsOverridePropertiesOfLowerSemanticsOnSameNode() {
        rule.setContent {
            Box(
                Modifier.testTag("tag")
                    .semantics { contentDescription = "high" }
                    .semantics { contentDescription = "low" }
            )
        }

        rule
            .onNodeWithTag("tag")
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("high"))
            )
    }

    @Test
    fun collectAccessibilityChildren_includeFakeNodes() {
        val tag = "tag1"
        rule.setContent {
            SimpleTestLayout(Modifier.clickable(role = Role.Button, onClick = {}).testTag(tag)) {
                BasicText("text")
            }
        }

        val node = rule.onNodeWithTag(tag, true).fetchSemanticsNode()
        val children = mutableListOf<SemanticsNode>()
        node.collectAccessibilityChildren(children)
        assertThat(children.count()).isEqualTo(2)
        assertThat(children.last().isFake).isTrue()
    }

    @Test
    fun children_doNotIncludeFakeNodes() {
        val tag = "tag1"
        rule.setContent {
            SimpleTestLayout(Modifier.clickable(role = Role.Button, onClick = {}).testTag(tag)) {
                BasicText("text")
            }
        }

        val node = rule.onNodeWithTag(tag, true).fetchSemanticsNode()
        val children = node.children
        assertThat(children.count()).isEqualTo(1)
        assertThat(children.last().isFake).isFalse()
    }

    @Test
    fun fakeSemanticsNode_usesValuesFromParent() {
        val tag = "tag1"
        rule.setContent {
            SimpleTestLayout(
                Modifier.offset(10.dp, 10.dp)
                    .clickable(role = Role.Button, onClick = {})
                    .testTag(tag)
            ) {
                BasicText("text")
            }
        }

        val node = rule.onNodeWithTag(tag, true).fetchSemanticsNode()
        val children = mutableListOf<SemanticsNode>()
        node.collectAccessibilityChildren(children)
        val fakeNode = children.first { it.isFake }

        // Ensure that the fake node uses the properties of the parent.
        assertThat(fakeNode.size).isNotEqualTo(IntSize.Zero)
        assertThat(fakeNode.boundsInRoot).isNotEqualTo(Rect.Zero)
        assertThat(fakeNode.touchBoundsInRoot).isNotEqualTo(Rect.Zero)
        assertThat(fakeNode.positionInRoot).isNotEqualTo(Offset.Zero)
        assertThat(fakeNode.boundsInWindow).isNotEqualTo(Rect.Zero)
        assertThat(fakeNode.positionInWindow).isNotEqualTo(Offset.Zero)
        assertThat(fakeNode.isTransparent).isFalse()
    }

    @Test
    fun removingMergedSubtree_updatesSemantics() {
        val label = "foo"
        val showSubtree = mutableStateOf(true)
        rule.setContent {
            SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(TestTag)) {
                if (showSubtree.value) {
                    SimpleTestLayout(Modifier.semantics { testProperty = label }) {}
                }
            }
        }

        rule.onNodeWithTag(TestTag).assertTestPropertyEquals(label)

        rule.runOnIdle { showSubtree.value = false }

        rule.onNodeWithTag(TestTag).assert(SemanticsMatcher.keyNotDefined(TestProperty))

        rule.onAllNodesWithText(label).assertCountEquals(0)
    }

    @Test
    fun addingNewMergedNode_updatesSemantics() {
        val label = "foo"
        val value = "bar"
        val showNewNode = mutableStateOf(false)
        rule.setContent {
            SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}.testTag(TestTag)) {
                SimpleTestLayout(Modifier.semantics { testProperty = label }) {}
                if (showNewNode.value) {
                    SimpleTestLayout(Modifier.semantics { stateDescription = value }) {}
                }
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assertTestPropertyEquals(label)
            .assertDoesNotHaveProperty(SemanticsProperties.StateDescription)

        rule.runOnIdle { showNewNode.value = true }

        rule.onNodeWithTag(TestTag).assertTestPropertyEquals(label).assertValueEquals(value)
    }

    @Test
    fun removingSubtreeWithoutSemanticsAsTopNode_updatesSemantics() {
        val label = "foo"
        val showSubtree = mutableStateOf(true)
        rule.setContent {
            SimpleTestLayout(Modifier.testTag(TestTag)) {
                if (showSubtree.value) {
                    SimpleTestLayout(Modifier.semantics { contentDescription = label }) {}
                }
            }
        }

        rule.onAllNodesWithContentDescription(label).assertCountEquals(1)

        rule.runOnIdle { showSubtree.value = false }

        rule.onAllNodesWithContentDescription(label).assertCountEquals(0)
    }

    @Test
    fun changingStackedSemanticsComponent_updatesSemantics() {
        val beforeLabel = "before"
        val afterLabel = "after"
        val isAfter = mutableStateOf(false)
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics {
                    contentDescription = if (isAfter.value) afterLabel else beforeLabel
                }
            ) {}
        }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(beforeLabel)

        rule.runOnIdle { isAfter.value = true }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(afterLabel)
    }

    @Test
    fun changingStackedSemanticsComponent_notTopMost_updatesSemantics() {
        val beforeLabel = "before"
        val afterLabel = "after"
        val isAfter = mutableStateOf(false)

        rule.setContent {
            SimpleTestLayout(Modifier.testTag("don't care")) {
                SimpleTestLayout(
                    Modifier.testTag(TestTag).semantics {
                        contentDescription = if (isAfter.value) afterLabel else beforeLabel
                    }
                ) {}
            }
        }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(beforeLabel)

        rule.runOnIdle { isAfter.value = true }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(afterLabel)
    }

    @Test
    fun changingSemantics_belowStackedLayoutNodes_updatesCorrectly() {
        val beforeLabel = "before"
        val afterLabel = "after"
        val isAfter = mutableStateOf(false)

        rule.setContent {
            SimpleTestLayout {
                SimpleTestLayout {
                    SimpleTestLayout(
                        Modifier.testTag(TestTag).semantics {
                            contentDescription = if (isAfter.value) afterLabel else beforeLabel
                        }
                    ) {}
                }
            }
        }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(beforeLabel)

        rule.runOnIdle { isAfter.value = true }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(afterLabel)
    }

    @Test
    fun changingSemantics_belowNodeMergedThroughBoundary_updatesCorrectly() {
        val beforeLabel = "before"
        val afterLabel = "after"
        val isAfter = mutableStateOf(false)

        rule.setContent {
            SimpleTestLayout(Modifier.testTag(TestTag).semantics(mergeDescendants = true) {}) {
                SimpleTestLayout(
                    Modifier.semantics {
                        testProperty = if (isAfter.value) afterLabel else beforeLabel
                    }
                ) {}
            }
        }

        rule.onNodeWithTag(TestTag).assertTestPropertyEquals(beforeLabel)

        rule.runOnIdle { isAfter.value = true }

        rule.onNodeWithTag(TestTag).assertTestPropertyEquals(afterLabel)
    }

    @Test
    fun mergeDescendants_doesNotCrossLayoutNodesUpward() {
        val label = "label"
        rule.setContent {
            SimpleTestLayout(Modifier.testTag(TestTag)) {
                SimpleTestLayout(Modifier.semantics(mergeDescendants = true) {}) {
                    SimpleTestLayout(Modifier.semantics { contentDescription = label }) {}
                }
            }
        }

        rule
            .onNodeWithTag(TestTag)
            .assertDoesNotHaveProperty(SemanticsProperties.ContentDescription)
        rule.onNodeWithContentDescription(label).assertExists()
    }

    @Test
    fun updateToNodeWithMultipleBoundaryChildren_updatesCorrectly() {
        // This test reproduced a bug that caused a ConcurrentModificationException when
        // detaching SemanticsNodes

        val beforeLabel = "before"
        val afterLabel = "after"
        val isAfter = mutableStateOf(false)

        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics {
                    contentDescription = if (isAfter.value) afterLabel else beforeLabel
                }
            ) {
                SimpleTestLayout(Modifier.semantics {}) {}
                SimpleTestLayout(Modifier.semantics {}) {}
            }
        }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(beforeLabel)

        rule.runOnIdle { isAfter.value = true }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(afterLabel)
    }

    @Test
    fun changingSemantics_doesNotReplaceNodesBelow() {
        // Regression test for b/148606417
        var nodeCount = 0
        val beforeLabel = "before"
        val afterLabel = "after"

        // Do different things in an attempt to defeat a sufficiently clever compiler
        val beforeAction = { println("this never gets called") }
        val afterAction = { println("neither does this") }

        val isAfter = mutableStateOf(false)

        val content: @Composable () -> Unit = { SimpleTestLayout { nodeCount++ } }

        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics {
                    contentDescription = if (isAfter.value) afterLabel else beforeLabel
                    onClick(
                        action = {
                            if (isAfter.value) afterAction() else beforeAction()
                            return@onClick true
                        }
                    )
                },
                content = content,
            )
        }

        // This isn't the important part, just makes sure everything is behaving as expected
        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(beforeLabel)
        assertThat(nodeCount).isEqualTo(1)

        rule.runOnIdle { isAfter.value = true }

        // Make sure everything is still behaving as expected
        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals(afterLabel)
        // This is the important part: make sure we didn't replace the identity due to unwanted
        // pivotal properties
        assertThat(nodeCount).isEqualTo(1)
    }

    @Test
    fun collapseSemanticsActions_prioritizeNonNullAction() {
        val actionLabel = "copy"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag)
                    .semantics { copyText(label = actionLabel, action = null) }
                    .semantics { copyText { true } }
            ) {}
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("collapse copyText") {
                    it.config.getOrNull(SemanticsActions.CopyText)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.CopyText)?.action?.invoke() == true
                }
            )
    }

    @Test
    fun collapseSemanticsActions_prioritizeNonNullLabel() {
        val actionLabel = "copy"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag)
                    .semantics { copyText { false } }
                    .semantics { copyText(label = actionLabel, action = { true }) }
            ) {}
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("collapse copyText") {
                    it.config.getOrNull(SemanticsActions.CopyText)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.CopyText)?.action?.invoke() == false
                }
            )
    }

    @Test
    fun collapseSemanticsActions_changeActionLabel_notMergeDescendants() {
        val actionLabel = "send"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag)
                    .semantics { onClick(label = actionLabel, action = null) }
                    .clickable {}
            ) {}
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("collapse onClick") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == actionLabel &&
                        rule.runOnIdle {
                            it.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
                        } == true
                }
            )
    }

    @Test
    fun collapseSemanticsActions_changeActionLabel_mergeDescendants() {
        val actionLabel = "send"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag)
                    .semantics(mergeDescendants = true) {
                        onClick(label = actionLabel, action = null)
                    }
                    .clickable {}
            ) {}
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("collapse onClick") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == actionLabel &&
                        rule.runOnIdle {
                            it.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
                        } == true
                }
            )
    }

    @Test
    fun mergeSemanticsActions_prioritizeNonNullAction_mergeDescendants_descendantMergeable() {
        val actionLabel = "show more"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics(mergeDescendants = true) {
                    expand(label = actionLabel, action = null)
                }
            ) {
                SimpleTestLayout(Modifier.semantics { expand { true } }) {}
            }
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("merge expand action") {
                    it.config.getOrNull(SemanticsActions.Expand)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.Expand)?.action?.invoke() == true
                }
            )
    }

    @Test
    fun mergeSemanticsActions_prioritizeNonNullLabel_mergeDescendants_descendantMergeable() {
        val actionLabel = "show more"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics(mergeDescendants = true) { expand { false } }
            ) {
                SimpleTestLayout(
                    Modifier.semantics { expand(label = actionLabel, action = { true }) }
                ) {}
            }
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("merge expand action") {
                    it.config.getOrNull(SemanticsActions.Expand)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.Expand)?.action?.invoke() == false
                }
            )
    }

    @Test
    fun mergeSemanticsActions_changeActionLabelNotWork_notMergeDescendants_descendantMergeable() {
        val actionLabel = "show less"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics { collapse(label = actionLabel, action = null) }
            ) {
                SimpleTestLayout(Modifier.semantics { collapse { true } }) {}
            }
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("merge collapse action") {
                    it.config.getOrNull(SemanticsActions.Collapse)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.OnClick)?.action == null
                }
            )
    }

    @Test
    fun mergeSemanticsActions_changeActionLabelNotWork_notMergeDescendants_descendantUnmergeable() {
        val actionLabel = "send"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics { onClick(label = actionLabel, action = null) }
            ) {
                SimpleTestLayout(Modifier.clickable {}) {}
            }
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("merge onClick") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.OnClick)?.action == null
                }
            )
    }

    @Test
    fun mergeSemanticsActions_changeActionLabelNotWork_mergeDescendants_descendantUnmergeable() {
        val actionLabel = "send"
        rule.setContent {
            SimpleTestLayout(
                Modifier.testTag(TestTag).semantics(mergeDescendants = true) {
                    onClick(label = actionLabel, action = null)
                }
            ) {
                SimpleTestLayout(Modifier.clickable {}) {}
            }
        }
        rule
            .onNodeWithTag(TestTag)
            .assert(
                SemanticsMatcher("merge onClick") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == actionLabel &&
                        it.config.getOrNull(SemanticsActions.OnClick)?.action == null
                }
            )
    }

    @Test
    fun testInspectorValue() {
        val properties: SemanticsPropertyReceiver.() -> Unit = {
            paneTitle = "testTitle"
            focused = false
            role = Role.Image
        }
        rule.setContent {
            val modifier = Modifier.semantics(true, properties) as InspectableValue

            assertThat(modifier.nameFallback).isEqualTo("semantics")
            assertThat(modifier.valueOverride).isNull()
            assertThat(modifier.inspectableElements.asIterable())
                .containsExactly(
                    ValueElement("mergeDescendants", true),
                    ValueElement(
                        "properties",
                        mapOf("PaneTitle" to "testTitle", "Focused" to false, "Role" to Role.Image),
                    ),
                )
        }
    }

    @Test
    fun testChildrenAreZSorted() {
        val child1 = "child1"
        val child2 = "child2"
        rule.setContent {
            SimpleTestLayout(Modifier.testTag(TestTag)) {
                SimpleTestLayout(Modifier.zIndex(1f).semantics { testTag = child1 }) {}
                SimpleTestLayout(Modifier.semantics { testTag = child2 }) {}
            }
        }

        val root = rule.onNodeWithTag(TestTag).fetchSemanticsNode("can't find node $TestTag")
        assertEquals(2, root.children.size)
        assertEquals(child2, root.children[0].config.getOrNull(SemanticsProperties.TestTag))
        assertEquals(child1, root.children[1].config.getOrNull(SemanticsProperties.TestTag))
    }

    @Test
    fun delegatedSemanticsPropertiesGetRead() {
        val node =
            object : DelegatingNode() {
                val inner = delegate(SemanticsMod { contentDescription = "hello world" })
            }

        rule.setContent { Box(Modifier.testTag(TestTag).elementFor(node)) }

        rule.onNodeWithTag(TestTag).assertContentDescriptionEquals("hello world")
    }

    @Test
    fun multipleDelegatesGetCombined() {
        val node =
            object : DelegatingNode() {
                val a = delegate(SemanticsMod { contentDescription = "hello world" })
                val b = delegate(SemanticsMod { testProperty = "bar" })
            }

        rule.setContent { Box(Modifier.testTag(TestTag).elementFor(node)) }

        rule
            .onNodeWithTag(TestTag)
            .assertContentDescriptionEquals("hello world")
            .assertTestPropertyEquals("bar")
    }

    @Test
    fun testBoundsInParent() {
        rule.setContent {
            with(LocalDensity.current) {
                Box(Modifier.size(100.toDp()).padding(10.toDp(), 20.toDp()).semantics {}) {
                    Box(Modifier.size(10.toDp()).offset(20.toDp(), 30.toDp())) {
                        Box(Modifier.size(1.toDp()).testTag(TestTag)) {}
                    }
                }
            }
        }

        rule.waitForIdle()

        val bounds = MutableRect(0f, 0f, 0f, 0f)
        rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().calculateBoundsInParent(bounds)
        assertEquals(Rect(20.0f, 30.0f, 21.0f, 31.0f), bounds.toRect())
    }

    @Test
    fun testBoundsInParent_boundsInRootWhenNoParent() {
        rule.setContent {
            with(LocalDensity.current) {
                Box(Modifier.size(100.toDp()).padding(10.toDp(), 20.toDp())) {
                    Box(Modifier.size(10.toDp()).offset(20.toDp(), 30.toDp())) {
                        Box(Modifier.size(1.toDp()).testTag(TestTag)) {}
                    }
                }
            }
        }

        rule.waitForIdle()

        val bounds = MutableRect(0f, 0f, 0f, 0f)
        rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().calculateBoundsInParent(bounds)
        assertEquals(Rect(30.0f, 50.0f, 31.0f, 51.0f), bounds.toRect())
    }

    @Test
    fun testBoundsInParent_boundsInRootWhenParentIsNotImportantForBounds() {
        val notImportantForBoundsSemanticsModifier =
            object : SemanticsModifierNode, Modifier.Node() {
                override val isImportantForBounds = false

                override fun SemanticsPropertyReceiver.applySemantics() {}
            }
        rule.setContent {
            with(LocalDensity.current) {
                Box(
                    Modifier.size(100.toDp())
                        .padding(10.toDp(), 20.toDp())
                        .elementFor(notImportantForBoundsSemanticsModifier)
                ) {
                    Box(Modifier.size(10.toDp()).offset(20.toDp(), 30.toDp())) {
                        Box(Modifier.size(1.toDp()).testTag(TestTag)) {}
                    }
                }
            }
        }

        rule.waitForIdle()

        val bounds = MutableRect(0f, 0f, 0f, 0f)
        rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().calculateBoundsInParent(bounds)
        assertEquals(Rect(30.0f, 50.0f, 31.0f, 51.0f), bounds.toRect())
    }

    @Test
    fun testRegenerateSemanticsId() {
        var reuseKey by mutableStateOf(0)
        rule.setContent { ReusableContent(reuseKey) { Box(Modifier.testTag(TestTag)) } }
        val oldId = rule.onNodeWithTag(TestTag).fetchSemanticsNode().id
        rule.runOnIdle { reuseKey = 1 }
        val newId = rule.onNodeWithTag(TestTag).fetchSemanticsNode().id

        assertNotEquals(oldId, newId)
    }

    @Test
    fun testSetTextSubstitution_annotatedString() {
        rule.setContent { Surface { Text(AnnotatedString("hello"), Modifier.testTag(TestTag)) } }

        val config = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config
        assertEquals(null, config.getOrNull(SemanticsProperties.IsShowingTextSubstitution))

        rule.runOnUiThread {
            config
                .getOrNull(SemanticsActions.SetTextSubstitution)
                ?.action
                ?.invoke(AnnotatedString("bonjour"))
        }

        rule.waitForIdle()

        var newConfig = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config
        // SetTextSubstitution doesn't trigger text update
        assertThat(newConfig.getOrNull(SemanticsProperties.Text))
            .containsExactly(AnnotatedString("hello"))
        assertEquals(
            AnnotatedString("bonjour"),
            newConfig.getOrNull(SemanticsProperties.TextSubstitution),
        )
        assertEquals(false, newConfig.getOrNull(SemanticsProperties.IsShowingTextSubstitution))

        rule.runOnUiThread {
            config.getOrNull(SemanticsActions.ShowTextSubstitution)?.action?.invoke(true)
        }

        rule.waitForIdle()

        newConfig = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config
        // ShowTextSubstitution triggers text update
        assertThat(newConfig.getOrNull(SemanticsProperties.Text))
            .containsExactly(AnnotatedString("hello"))
        assertEquals(
            AnnotatedString("bonjour"),
            newConfig.getOrNull(SemanticsProperties.TextSubstitution),
        )
        assertEquals(true, newConfig.getOrNull(SemanticsProperties.IsShowingTextSubstitution))
    }

    @Test
    fun testSetTextSubstitution_simpleString() {
        rule.setContent { Surface { Text("hello", Modifier.testTag(TestTag)) } }

        val config = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config
        assertEquals(null, config.getOrNull(SemanticsProperties.IsShowingTextSubstitution))

        rule.runOnUiThread {
            config
                .getOrNull(SemanticsActions.SetTextSubstitution)
                ?.action
                ?.invoke(AnnotatedString("bonjour"))
        }

        rule.waitForIdle()

        var newConfig = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config
        // SetTextSubstitution doesn't trigger text update
        assertThat(newConfig.getOrNull(SemanticsProperties.Text))
            .containsExactly(AnnotatedString("hello"))
        assertEquals(
            AnnotatedString("bonjour"),
            newConfig.getOrNull(SemanticsProperties.TextSubstitution),
        )
        assertEquals(false, newConfig.getOrNull(SemanticsProperties.IsShowingTextSubstitution))

        rule.runOnUiThread {
            config.getOrNull(SemanticsActions.ShowTextSubstitution)?.action?.invoke(true)
        }

        rule.waitForIdle()

        newConfig = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config
        // ShowTextSubstitution triggers text update
        assertThat(newConfig.getOrNull(SemanticsProperties.Text))
            .containsExactly(AnnotatedString("hello"))
        assertEquals(
            AnnotatedString("bonjour"),
            newConfig.getOrNull(SemanticsProperties.TextSubstitution),
        )
        assertEquals(true, newConfig.getOrNull(SemanticsProperties.IsShowingTextSubstitution))
    }

    @Test
    fun testGetTextSizeFromTextLayoutResult() {
        var density = Float.NaN
        rule.setContent {
            with(LocalDensity.current) { density = 1.sp.toPx() }
            Surface { Text(AnnotatedString("hello"), Modifier.testTag(TestTag), fontSize = 14.sp) }
        }

        val config = rule.onNodeWithTag(TestTag, true).fetchSemanticsNode().config

        val textLayoutResult: TextLayoutResult
        val textLayoutResults = mutableListOf<TextLayoutResult>()
        val getLayoutResult =
            config[SemanticsActions.GetTextLayoutResult].action?.invoke(textLayoutResults)

        assertEquals(true, getLayoutResult)

        textLayoutResult = textLayoutResults[0]
        val result = textLayoutResult.layoutInput

        assertEquals(density, result.density.density)
        assertEquals(14.0f, result.style.fontSize.value)
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_fullyVisibleChild_usesTouchTarget() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            val viewConfig = LocalViewConfiguration.current
            val newConfig =
                object : ViewConfiguration by viewConfig {
                    override val minimumTouchTargetSize: DpSize
                        get() = DpSize(40.dp, 40.dp)
                }
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 1f),
                LocalViewConfiguration provides newConfig,
            ) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        Box(
                            Modifier.size(20.dp).offset(50.dp, 50.dp).clickable {}.testTag("child1")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child1")) childNode = it }
            // takes minimum touch target into account
            assertThat(childNode?.adjustedBounds).isEqualTo(IntRect(40, 40, 80, 80))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_fullyVisibleChild() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        Box(Modifier.size(100.dp).importantWithTestTag("child1"))
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child1")) childNode = it }
            assertThat(childNode?.adjustedBounds).isEqualTo(IntRect(0, 0, 100, 100))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_partiallyVisibleChild() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 50.dp).importantWithTestTag("child1")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child1")) childNode = it }
            // Child is at 0, 50 with size 100x100.
            // Parent is at 0, 0 with size 200x200.
            // Scrolling container is at 0, 0 with size 100x100.
            // Child is partially visible in the scrolling container (0, 50, 100, 100).
            assertThat(childNode?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 100))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_partiallyVisibleChild_usesTouchTarget() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            val viewConfig = LocalViewConfiguration.current
            val newConfig =
                object : ViewConfiguration by viewConfig {
                    override val minimumTouchTargetSize: DpSize
                        get() = DpSize(40.dp, 40.dp)
                }
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 1f),
                LocalViewConfiguration provides newConfig,
            ) {
                Box(Modifier.height(200.dp)) {
                    Column(
                        Modifier.height(100.dp).verticalScroll(rememberScrollState())
                    ) { // scrolling container
                        Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                            Box(
                                Modifier.size(20.dp)
                                    .offset(10.dp, 90.dp)
                                    .clickable {}
                                    .testTag("child1")
                            )
                        }
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child1")) childNode = it }
            // Child is at 10, 90 with size 20x20.
            // Minimum touch target size is 40x40.
            assertThat(childNode?.adjustedBounds).isEqualTo(IntRect(0, 80, 40, 120))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleClickableMergingParent_fullyVisibleChildAtEdge_reportsTouchBounds() {
        fullyVisibleChildAtParentEdge_reportsTouchBounds(clickableParent = true)
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_fullyVisibleChildAtEdge_reportsTouchBounds() {
        fullyVisibleChildAtParentEdge_reportsTouchBounds(clickableParent = false)
    }

    private fun fullyVisibleChildAtParentEdge_reportsTouchBounds(clickableParent: Boolean) {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            val viewConfig = LocalViewConfiguration.current
            val newConfig =
                object : ViewConfiguration by viewConfig {
                    override val minimumTouchTargetSize: DpSize
                        get() = DpSize(40.dp, 40.dp)
                }
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 1f),
                LocalViewConfiguration provides newConfig,
            ) {
                Box(Modifier.height(200.dp)) {
                    Column(
                        Modifier.width(100.dp).height(100.dp).verticalScroll(rememberScrollState())
                    ) { // scrolling container (0-100)
                        Box(Modifier.size(100.dp, 70.dp))
                        // Merging parent at 70-120. Visible part: 70-100.
                        val parentModifier =
                            if (clickableParent) Modifier.clickable {}
                            else Modifier.semantics(true) {}
                        Box(Modifier.size(100.dp, 50.dp).then(parentModifier)) {
                            // Fully visible 20x20 clickable child at 75-95 whose 40x40 touch target
                            // (65-105) extends above the parent's top edge.
                            Box(
                                Modifier.offset(40.dp, 5.dp)
                                    .size(20.dp)
                                    .clickable {}
                                    .testTag("child")
                            )
                        }
                    }
                }
            }
        }

        rule.runOnIdle {
            val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            var childNode: AdjustedSemanticsNode? = null
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child")) childNode = it }
            val expected = childNode!!.semanticsNode.touchBoundsInRoot.roundToIntRect()
            // A fully visible child keeps reporting its touchBoundsInRoot, same as it would
            // outside of a partially visible merging parent.
            assertThat(childNode?.adjustedBounds).isEqualTo(expected)
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleClickableMergingParent_partiallyVisibleChild_usesTouchTarget() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            val viewConfig = LocalViewConfiguration.current
            val newConfig =
                object : ViewConfiguration by viewConfig {
                    override val minimumTouchTargetSize: DpSize
                        get() = DpSize(40.dp, 40.dp)
                }
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 1f),
                LocalViewConfiguration provides newConfig,
            ) {
                Box(Modifier.height(200.dp)) {
                    Column(
                        Modifier.height(100.dp).verticalScroll(rememberScrollState())
                    ) { // scrolling container
                        Box(Modifier.size(200.dp).clickable {}) { // clickable merging parent
                            Box(
                                Modifier.size(20.dp)
                                    .offset(10.dp, 90.dp)
                                    .clickable {}
                                    .testTag("child1")
                            )
                        }
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child1")) childNode = it }
            // Same as the non-clickable parent case: child keeps its minimum touch target bounds.
            assertThat(childNode?.adjustedBounds).isEqualTo(IntRect(0, 80, 40, 120))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_fullyOffscreenChild() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        Box(
                            Modifier.size(100.dp)
                                .offset(0.dp, 100.dp)
                                .importantWithTestTag("child1")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("child1")) childNode = it }
            // Child is at 0, 100 with size 100x100.
            // Parent is at 0, 0 with size 200x200.
            // Scrolling container is at 0, 0 with size 100x100.
            // Child is fully offscreen in the scrolling container.
            // We expect it to be reported with its unclipped bounds.
            assertThat(childNode?.adjustedBounds).isEqualTo(IntRect(0, 100, 100, 200))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleClickableMergingParent_fullyOffscreenChild() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.width(100.dp).height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container (0-100)
                    Box(Modifier.size(100.dp, 75.dp))
                    // Clickable merging parent (like a Button) at 75-125. Visible part: 75-100.
                    Box(Modifier.size(50.dp).clickable {}.testTag("button")) {
                        // Child at 105-125 (y = 30 inside the button), fully offscreen.
                        Box(
                            Modifier.size(50.dp, 20.dp)
                                .offset(0.dp, 30.dp)
                                .importantWithTestTag("text")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var buttonNode: AdjustedSemanticsNode? = null
        var textNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("button")) buttonNode = it
                if (it.semanticsNode.isTestTag("text")) textNode = it
            }
            // Button is reported with its visible bounds.
            assertThat(buttonNode?.adjustedBounds).isEqualTo(IntRect(0, 75, 50, 100))
            // Text is fully offscreen but its clickable merging parent is partially visible, so
            // it's still reported with its unclipped bounds.
            assertThat(textNode?.adjustedBounds).isEqualTo(IntRect(0, 105, 50, 125))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleClickableMergingParent_partiallyVisibleChild() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.width(100.dp).height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container (0-100)
                    Box(Modifier.size(100.dp, 75.dp))
                    // Clickable merging parent at 75-125. Visible part: 75-100.
                    Box(Modifier.size(50.dp).clickable {}) {
                        // Child at 85-105. Visible part: 85-100.
                        Box(
                            Modifier.size(50.dp, 20.dp)
                                .offset(0.dp, 10.dp)
                                .importantWithTestTag("text")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var textNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue { if (it.semanticsNode.isTestTag("text")) textNode = it }
            // Partially visible child keeps reporting its clipped bounds.
            assertThat(textNode?.adjustedBounds).isEqualTo(IntRect(0, 85, 50, 100))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleClickableMergingParent_visibleAndOffscreenChildren() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.width(100.dp).height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container (0-100)
                    Box(Modifier.size(100.dp, 50.dp))
                    // Clickable merging parent at 50-150. Visible part: 50-100.
                    Column(Modifier.size(100.dp).clickable {}) {
                        // 50-70, fully visible.
                        Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("title"))
                        Box(Modifier.size(100.dp, 40.dp))
                        // 110-130, fully offscreen.
                        Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("subtitle"))
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var titleNode: AdjustedSemanticsNode? = null
        var subtitleNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("title")) titleNode = it
                if (it.semanticsNode.isTestTag("subtitle")) subtitleNode = it
            }
            assertThat(titleNode?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 70))
            assertThat(subtitleNode?.adjustedBounds).isEqualTo(IntRect(0, 110, 100, 130))
        }
    }

    @Test
    fun getSemanticNodes_fullyOffscreenClickableMergingParent_parentAndChildrenIgnored() {
        fullyOffscreenMergingParent_parentAndChildrenIgnored(clickableParent = true)
    }

    @Test
    fun getSemanticNodes_fullyOffscreenMergingParent_parentAndChildrenIgnored() {
        fullyOffscreenMergingParent_parentAndChildrenIgnored(clickableParent = false)
    }

    private fun fullyOffscreenMergingParent_parentAndChildrenIgnored(clickableParent: Boolean) {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.width(100.dp).height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container (0-100)
                    Box(Modifier.size(100.dp, 120.dp))
                    // Merging parent at 120-170, fully offscreen.
                    val parentModifier =
                        if (clickableParent) Modifier.clickable {} else Modifier.semantics(true) {}
                    Box(Modifier.size(50.dp).then(parentModifier).testTag("parent")) {
                        Box(Modifier.size(50.dp, 20.dp).importantWithTestTag("text"))
                    }
                }
            }
        }

        rule.runOnIdle {
            val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            var parentNode: AdjustedSemanticsNode? = null
            var textNode: AdjustedSemanticsNode? = null
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("parent")) parentNode = it
                if (it.semanticsNode.isTestTag("text")) textNode = it
            }
            // A fully offscreen merging node is ignored altogether, including its children.
            assertThat(parentNode).isNull()
            assertThat(textNode).isNull()
        }
    }

    @Test
    fun getSemanticNodes_fullyVisibleClickableMergingParentAtEdge_usesRegularPath() {
        fullyVisibleMergingParentAtEdge_usesRegularPath(clickableParent = true)
    }

    @Test
    fun getSemanticNodes_fullyVisibleMergingParentAtEdge_usesRegularPath() {
        fullyVisibleMergingParentAtEdge_usesRegularPath(clickableParent = false)
    }

    private fun fullyVisibleMergingParentAtEdge_usesRegularPath(clickableParent: Boolean) {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.width(100.dp).height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container (0-100)
                    Box(Modifier.size(100.dp, 50.dp))
                    // Merging parent at 50-100, fully visible and touching the bottom edge.
                    val parentModifier =
                        if (clickableParent) Modifier.clickable {} else Modifier.semantics(true) {}
                    Box(Modifier.size(100.dp, 50.dp).then(parentModifier).testTag("parent")) {
                        // 50-70, fully visible.
                        Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("title"))
                        // Drawn outside of the parent at 110-130, fully offscreen. Since the
                        // parent is fully visible, the special offscreen handling must not kick in.
                        Box(
                            Modifier.offset(0.dp, 60.dp)
                                .size(100.dp, 20.dp)
                                .importantWithTestTag("overflow")
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            var parentNode: AdjustedSemanticsNode? = null
            var titleNode: AdjustedSemanticsNode? = null
            var overflowNode: AdjustedSemanticsNode? = null
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("parent")) parentNode = it
                if (it.semanticsNode.isTestTag("title")) titleNode = it
                if (it.semanticsNode.isTestTag("overflow")) overflowNode = it
            }
            assertThat(parentNode?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 100))
            assertThat(titleNode?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 70))
            assertThat(overflowNode).isNull()
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenFullyOverlapped_fullyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) fully visible
                        Box(Modifier.size(50.dp).importantWithTestTag("child1"))
                        // Child 2 (top) fully visible. Covers Child 1.
                        Box(Modifier.size(50.dp).importantWithTestTag("child2"))
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is fully visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 0, 50, 50))
            // Child 1 (bottom) is fully covered. Not added.
            assertThat(child1Node).isNull()
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenFullyOverlapped_partiallyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) partially visible
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 50.dp).importantWithTestTag("child1")
                        )
                        // Child 2 (top) partially visible. Covers Child 1.
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 50.dp).importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is partially visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 100))
            // Child 1 (bottom) is fully covered. Not added.
            assertThat(child1Node).isNull()
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenFullyOverlapped_fullyOffscreen() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) fully offscreen
                        Box(
                            Modifier.size(50.dp).offset(0.dp, 150.dp).importantWithTestTag("child1")
                        )
                        // Child 2 (top) fully offscreen. Covers Child 1.
                        Box(
                            Modifier.size(50.dp).offset(0.dp, 150.dp).importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is fully offscreen. Added with unclipped bounds.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 150, 50, 200))
            // Child 1 (bottom) is fully covered. Not added.
            assertThat(child1Node).isNull()
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_bothFullyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) fully visible (10-60)
                        Box(Modifier.size(50.dp).offset(0.dp, 10.dp).importantWithTestTag("child1"))
                        // Child 2 (top) fully visible (40-90). Covers Child 1 (40-60).
                        Box(Modifier.size(50.dp).offset(0.dp, 40.dp).importantWithTestTag("child2"))
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is fully visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 40, 50, 90))
            // Child 1 (bottom) is partially covered by Child 2.
            // Child 1 bounds: 10-60. Covered: 40-60. Visible: 10-40.
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 10, 50, 40))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_bothFullyOffscreen() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) fully offscreen (120-170)
                        Box(
                            Modifier.size(50.dp).offset(0.dp, 120.dp).importantWithTestTag("child1")
                        )
                        // Child 2 (top) fully offscreen (150-200). Covers child 1 (150-170).
                        Box(
                            Modifier.size(50.dp).offset(0.dp, 150.dp).importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is fully offscreen. Added with unclipped bounds.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 150, 50, 200))
            // Child 1 (bottom) is partially covered by Child 2.
            // Child 1 bounds: 120-170. Covered: 150-170. Uncovered: 120-150.
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 120, 50, 150))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_bothPartiallyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) partially visible (40-140). Visible part: 40-100.
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 40.dp).importantWithTestTag("child1")
                        )
                        // Child 2 (top) partially visible (60-160). Visible part: 60-100. Covers
                        // Child 1 (60-100).
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 60.dp).importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is partially visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 60, 100, 100))
            // Child 1 (bottom) is partially visible (40-100).
            // Covered by Child 2 (60-100).
            // Remaining: 40-60.
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 40, 100, 60))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_topFullyVisible_bottomPartiallyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) partially visible (40-140). Visible part: 40-100.
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 40.dp).importantWithTestTag("child1")
                        )
                        // Child 2 (top) fully visible (10-60). Covers Child 1 (40-60).
                        Box(
                            Modifier.height(50.dp)
                                .width(100.dp)
                                .offset(0.dp, 10.dp)
                                .importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is fully visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 10, 100, 60))
            // Child 1 (bottom) is partially visible (40-100).
            // Covered by Child 2 (40-60).
            // Remaining: 60-100.
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 60, 100, 100))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_topPartiallyVisible_bottomFullyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) fully visible (10-60).
                        Box(Modifier.size(50.dp).offset(0.dp, 10.dp).importantWithTestTag("child1"))
                        // Child 2 (top) partially visible (40-140). Visible part: 40-100. Covers
                        // Child 1 (40-60).
                        Box(
                            Modifier.size(100.dp).offset(0.dp, 40.dp).importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is partially visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 40, 100, 100))
            // Child 1 (bottom) is fully visible (10-60).
            // Covered by Child 2 (40-60).
            // Remaining: 10-40.
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 10, 50, 40))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_topPartiallyVisible_bottomFullyOffscreen() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) is fully offscreen (120-170).
                        Box(
                            Modifier.size(50.dp).offset(0.dp, 120.dp).importantWithTestTag("child1")
                        )
                        // Child 2 (top) partially visible (80-130). Visible part: 80-100. Covers
                        // Child 1 (120-130).
                        Box(Modifier.size(50.dp).offset(0.dp, 80.dp).importantWithTestTag("child2"))
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is partially visible. Added.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 80, 50, 100))
            // Child 1 (bottom) is fully offscreen (120-170).
            // Covered by Child 2 (80-130) which reported visible bounds are (80-100).
            // Remaining: 120-170.
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 120, 50, 170))
        }
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_childrenPartiallyOverlapped_topFullyOffscreen_bottomPartiallyVisible() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        // Child 1 (bottom) partially visible (80-130). Visible part: 80-100.
                        Box(Modifier.size(50.dp).offset(0.dp, 80.dp).importantWithTestTag("child1"))
                        // Child 2 (top) is fully offscreen (120-170). Covers child 1 (120-130).
                        Box(
                            Modifier.size(50.dp).offset(0.dp, 120.dp).importantWithTestTag("child2")
                        )
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var child1Node: AdjustedSemanticsNode? = null
        var child2Node: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("child1")) child1Node = it
                if (it.semanticsNode.isTestTag("child2")) child2Node = it
            }
            // Child 2 (top) is fully offscreen. Added with unclipped bounds.
            assertThat(child2Node?.adjustedBounds).isEqualTo(IntRect(0, 120, 50, 170))
            // Child 1 (bottom) is partially visible (80-100).
            // Its offscreen part (100-130) is partially covered by Child 2 (120-130).
            // Uncovered part is (80-120).
            assertThat(child1Node?.adjustedBounds).isEqualTo(IntRect(0, 80, 50, 100))
        }
    }

    @Test
    fun uncoveredSemanticsNodes_occludedByInteractionBarrier_pruned() {
        lateinit var semanticsOwner: SemanticsOwner
        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(Modifier.size(200.dp)) {
                    // Background node (under barrier, should be pruned)
                    Box(Modifier.size(100.dp).importantWithTestTag("background"))

                    // Barrier node (covers background)
                    Box(Modifier.size(200.dp).interactionBarrier())

                    // Child node (inside barrier, should NOT be pruned)
                    Box(Modifier.size(200.dp).interactionBarrier()) {
                        Box(Modifier.size(50.dp).importantWithTestTag("child"))
                    }
                }
            }
        }

        val nodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
        var backgroundNode: AdjustedSemanticsNode? = null
        var childNode: AdjustedSemanticsNode? = null

        rule.runOnIdle {
            nodes.forEachValue {
                if (it.semanticsNode.isTestTag("background")) backgroundNode = it
                if (it.semanticsNode.isTestTag("child")) childNode = it
            }
            // Background is covered by barrier, should be pruned
            assertThat(backgroundNode).isNull()
            // Child is inside barrier branch, should not be pruned
            assertThat(childNode).isNotNull()
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun hintText_mergePolicy_prefersParentValue() {
        val merged =
            SemanticsProperties.HintText.merge(
                parentValue = "Parent hint",
                childValue = "Child hint",
            )
        assertThat(merged).isEqualTo("Parent hint")
    }

    @Test
    fun hintText_mergePolicy_fallsBackToChildWhenNoParent() {
        val merged =
            SemanticsProperties.HintText.merge(parentValue = null, childValue = "Child hint")
        assertThat(merged).isEqualTo("Child hint")
    }

    private fun SemanticsNode.isTestTag(testTag: String) =
        this.unmergedConfig.getOrNull(SemanticsProperties.TestTag) == testTag

    @Test
    fun testSemanticsUpdatedWhenMovedBetweenLayouts() {
        var moveContent by mutableStateOf(false)

        rule.setContent {
            val movableContent = remember {
                movableContentOf {
                    Box(
                        Modifier.size(50.dp)
                            .semantics { contentDescription = "Movable Box" }
                            .testTag("semantics_child")
                    )
                }
            }

            Box {
                if (moveContent) {
                    Box(Modifier.testTag("slot_1_parent")) { movableContent() }
                } else {
                    Box(Modifier.testTag("slot_0_parent")) { movableContent() }
                }
            }
        }

        rule.onNodeWithTag("slot_0_parent").assertExists()
        rule.onNodeWithTag("slot_1_parent").assertDoesNotExist()

        rule
            .onNode(hasTestTag("semantics_child") and hasParent(hasTestTag("slot_0_parent")))
            .assertExists()
        rule
            .onNode(hasTestTag("semantics_child") and hasParent(hasTestTag("slot_1_parent")))
            .assertDoesNotExist()

        rule.runOnIdle { moveContent = true }

        rule.onNodeWithTag("slot_1_parent").assertExists()
        rule.onNodeWithTag("slot_0_parent").assertDoesNotExist()

        rule
            .onNode(hasTestTag("semantics_child") and hasParent(hasTestTag("slot_1_parent")))
            .assertExists()
        rule
            .onNode(hasTestTag("semantics_child") and hasParent(hasTestTag("slot_0_parent")))
            .assertDoesNotExist()
    }

    @Test
    fun testSemanticsUpdatedWhenReused() {
        var key by mutableStateOf(true)

        rule.setContent {
            Box {
                ReusableContent(key) {
                    Box(
                        Modifier.offset(if (key) 0.dp else 20.dp, if (key) 0.dp else 30.dp)
                            .size(if (key) 50.dp else 100.dp)
                            .semantics { contentDescription = "Reusable Box" }
                            .testTag("semantics_child")
                    )
                }
            }
        }

        rule
            .onNodeWithTag("semantics_child")
            .assertLeftPositionInRootIsEqualTo(0.dp)
            .assertTopPositionInRootIsEqualTo(0.dp)
            .assertWidthIsEqualTo(50.dp)
            .assertHeightIsEqualTo(50.dp)
        rule.onNodeWithContentDescription("Reusable Box").assertExists()

        rule.runOnIdle { key = false }

        rule
            .onNodeWithTag("semantics_child")
            .assertLeftPositionInRootIsEqualTo(20.dp)
            .assertTopPositionInRootIsEqualTo(30.dp)
            .assertWidthIsEqualTo(100.dp)
            .assertHeightIsEqualTo(100.dp)
        rule.onNodeWithContentDescription("Reusable Box").assertExists()
    }

    // Partially visible merging node in a scrolling container: edge cases.

    private lateinit var mergingSemanticsOwner: SemanticsOwner

    private fun setMergingContent(minTouchTarget: DpSize? = null, content: @Composable () -> Unit) {
        rule.setContent {
            mergingSemanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            val viewConfig = LocalViewConfiguration.current
            val config =
                if (minTouchTarget == null) {
                    viewConfig
                } else {
                    object : ViewConfiguration by viewConfig {
                        override val minimumTouchTargetSize: DpSize
                            get() = minTouchTarget
                    }
                }
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 1f),
                LocalViewConfiguration provides config,
            ) {
                content()
            }
        }
    }

    private fun uncoveredNodesByTag(): Map<String, AdjustedSemanticsNode> {
        val result = mutableMapOf<String, AdjustedSemanticsNode>()
        rule.runOnIdle {
            mergingSemanticsOwner
                .getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
                .forEachValue {
                    val tag = it.semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.TestTag)
                    if (tag != null) result[tag] = it
                }
        }
        return result
    }

    /** Same predicate as `setInvisibleIfEmptyBounds` in the accessibility delegate. */
    private val AdjustedSemanticsNode.visibleToUser: Boolean
        get() = !semanticsNode.clippedTouchBoundsInRoot.isEmpty

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_offscreenChildDoesNotShrinkNodeOutsideContainer() {
        setMergingContent {
            Column(Modifier.width(100.dp)) {
                // 0-100, outside (above) the scrolling container.
                Box(Modifier.size(100.dp, 100.dp).importantWithTestTag("above"))
                // Scrolling container at 100-200, scrolled by 50.
                Box(Modifier.size(100.dp).verticalScroll(rememberScrollState(50))) {
                    Column {
                        // Merging parent at 50-150 in root. Visible part: 100-150.
                        Column(Modifier.size(100.dp).semantics(true) {}) {
                            // 50-100: fully clipped by the container, overlaps "above".
                            Box(Modifier.size(100.dp, 50.dp).importantWithTestTag("offscreen"))
                            // 100-150: visible.
                            Box(Modifier.size(100.dp, 50.dp).importantWithTestTag("visible"))
                        }
                        Box(Modifier.size(100.dp, 200.dp))
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["offscreen"]?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 100))
        assertThat(nodes["offscreen"]!!.visibleToUser).isFalse()
        assertThat(nodes["visible"]?.adjustedBounds).isEqualTo(IntRect(0, 100, 100, 150))
        // "above" is not covered by anything that is actually on screen.
        assertThat(nodes["above"]?.adjustedBounds).isEqualTo(IntRect(0, 0, 100, 100))
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_offscreenChildDoesNotRemoveNodeOutsideContainer() {
        setMergingContent {
            Column(Modifier.width(100.dp)) {
                // 0-100, outside (above) the scrolling container.
                Box(Modifier.size(100.dp, 100.dp).importantWithTestTag("above"))
                // Scrolling container at 100-200, scrolled by 100.
                Box(Modifier.size(100.dp).verticalScroll(rememberScrollState(100))) {
                    Column {
                        // Merging parent at 0-200 in root. Visible part: 100-200.
                        Column(Modifier.size(100.dp, 200.dp).semantics(true) {}) {
                            // 0-100: fully clipped, exactly on top of "above".
                            Box(Modifier.size(100.dp, 100.dp).importantWithTestTag("offscreen"))
                            Box(Modifier.size(100.dp, 100.dp).importantWithTestTag("visible"))
                        }
                        Box(Modifier.size(100.dp, 200.dp))
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["offscreen"]?.adjustedBounds).isEqualTo(IntRect(0, 0, 100, 100))
        assertWithMessage("node outside of the scrolling container must still be reported")
            .that(nodes["above"]?.adjustedBounds)
            .isEqualTo(IntRect(0, 0, 100, 100))
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_visibleChildTouchPaddingDoesNotShrinkNodeOutsideContainer() {
        setMergingContent(minTouchTarget = DpSize(40.dp, 40.dp)) {
            Column(Modifier.width(100.dp)) {
                // x 60-80, y 0-100, outside (above) the scrolling container.
                Box(Modifier.offset(x = 60.dp).size(20.dp, 100.dp).importantWithTestTag("above"))
                // Scrolling container at 100-200, scrolled by 30.
                Box(Modifier.size(100.dp).verticalScroll(rememberScrollState(30))) {
                    Column {
                        // Merging parent at 70-130 in root. Visible part: 100-130.
                        Box(Modifier.size(100.dp, 60.dp).semantics(true) {}) {
                            // x 0-40, y 70-100: fully clipped, does not overlap "above".
                            Box(Modifier.size(40.dp, 30.dp).importantWithTestTag("offscreen"))
                            // x 60-80, y 100-120: visible. Its 40x40 touch target (90-130) extends
                            // 10px above the scrolling container, over "above".
                            Box(
                                Modifier.offset(60.dp, 30.dp)
                                    .size(20.dp)
                                    .clickable {}
                                    .testTag("icon")
                            )
                        }
                        Box(Modifier.size(100.dp, 200.dp))
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["icon"]!!.visibleToUser).isTrue()
        // Like in the regular path, only the *clipped* touch bounds occlude other nodes.
        assertThat(nodes["above"]?.adjustedBounds).isEqualTo(IntRect(60, 0, 80, 100))
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_visibleChildPartiallyCoveredByOverlay() {
        setMergingContent {
            Box(Modifier.size(100.dp)) {
                Box(Modifier.size(100.dp).verticalScroll(rememberScrollState(50))) {
                    Column {
                        // Merging parent at -50..50 in root. Visible part: 0-50.
                        Column(Modifier.size(100.dp).semantics(true) {}) {
                            Box(Modifier.size(100.dp, 50.dp).importantWithTestTag("offscreen"))
                            // 0-50, visible, lower half covered by the overlay.
                            Box(Modifier.size(100.dp, 50.dp).importantWithTestTag("visible"))
                        }
                        Box(Modifier.size(100.dp, 200.dp))
                    }
                }
                // Overlay drawn on top at 25-50.
                Box(Modifier.offset(y = 25.dp).size(100.dp, 25.dp).importantWithTestTag("overlay"))
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["offscreen"]?.adjustedBounds).isEqualTo(IntRect(0, -50, 100, 0))
        // Same result as the regular path would give.
        assertThat(nodes["visible"]?.adjustedBounds).isEqualTo(IntRect(0, 0, 100, 25))
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_visibleChildFullyCoveredByOverlay_pruned() {
        setMergingContent {
            Box(Modifier.size(100.dp)) {
                Box(Modifier.size(100.dp).verticalScroll(rememberScrollState(50))) {
                    Column {
                        // Merging parent at -50..50 in root. Visible part: 0-50.
                        Box(Modifier.size(100.dp).semantics(true) {}.testTag("parent")) {
                            Box(Modifier.size(100.dp, 50.dp).importantWithTestTag("offscreen"))
                            // x 0-50, y 0-50: visible but fully covered by the overlay.
                            Box(
                                Modifier.offset(y = 50.dp)
                                    .size(50.dp, 50.dp)
                                    .importantWithTestTag("covered")
                            )
                        }
                        Box(Modifier.size(100.dp, 200.dp))
                    }
                }
                // Overlay drawn on top at x 0-50, y 0-50.
                Box(Modifier.size(50.dp, 50.dp).importantWithTestTag("overlay"))
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["parent"]).isNotNull()
        assertThat(nodes["offscreen"]).isNotNull()
        assertThat(nodes["covered"]).isNull()
    }

    @Test
    fun getSemanticNodes_mergingParentClippedByOuterScrollOfNestedScroll_reportsOffscreenChild() {
        setMergingContent {
            // Outer vertical scrolling container 0-100.
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                // Inner horizontal scrolling container; it is itself only partially visible.
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    // Merging parent at 0-150, fully inside the Row, partially visible in the
                    // outer container.
                    Box(Modifier.size(100.dp, 150.dp).semantics(true) {}.testTag("parent")) {
                        Box(Modifier.size(100.dp, 50.dp).importantWithTestTag("top"))
                        // 120-140: clipped by the outer container.
                        Box(
                            Modifier.offset(y = 120.dp)
                                .size(100.dp, 20.dp)
                                .importantWithTestTag("bottom")
                        )
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["parent"]?.adjustedBounds).isEqualTo(IntRect(0, 0, 100, 100))
        assertThat(nodes["top"]?.adjustedBounds).isEqualTo(IntRect(0, 0, 100, 50))
        assertThat(nodes["bottom"]?.adjustedBounds).isEqualTo(IntRect(0, 120, 100, 140))
        assertThat(nodes["bottom"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_nestedFullyOffscreenMergingChild_reported() {
        setMergingContent(minTouchTarget = DpSize(40.dp, 40.dp)) {
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.size(100.dp, 75.dp))
                // Merging card at 75-175. Visible part: 75-100.
                Column(Modifier.size(100.dp).semantics(true) {}.testTag("card")) {
                    Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("title")) // 75-95
                    Box(Modifier.size(100.dp, 15.dp))
                    // Nested clickable merging node at 110-150, fully offscreen.
                    Box(Modifier.size(100.dp, 40.dp).clickable {}.testTag("button")) {
                        Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("label")) // 110-130
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["card"]?.adjustedBounds).isEqualTo(IntRect(0, 75, 100, 100))
        assertThat(nodes["title"]?.adjustedBounds).isEqualTo(IntRect(0, 75, 100, 95))
        assertThat(nodes["title"]!!.visibleToUser).isTrue()
        assertThat(nodes["button"]?.adjustedBounds).isEqualTo(IntRect(0, 110, 100, 150))
        assertThat(nodes["button"]!!.visibleToUser).isFalse()
        assertThat(nodes["label"]?.adjustedBounds).isEqualTo(IntRect(0, 110, 100, 130))
        assertThat(nodes["label"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_nestedPartiallyVisibleMergingChild() {
        setMergingContent(minTouchTarget = DpSize(40.dp, 40.dp)) {
            Box(Modifier.height(200.dp)) {
                Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.size(100.dp, 50.dp))
                    // Merging card at 50-150. Visible part: 50-100.
                    Column(Modifier.size(100.dp).semantics(true) {}) {
                        Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("title")) // 50-70
                        Box(Modifier.size(100.dp, 20.dp)) // 70-90
                        // Nested clickable at 90-130, partially visible (90-100).
                        Box(Modifier.size(100.dp, 40.dp).clickable {}.testTag("button")) {
                            // 90-100 visible.
                            Box(Modifier.size(100.dp, 10.dp).importantWithTestTag("icon"))
                            // 110-130 offscreen.
                            Box(
                                Modifier.offset(y = 20.dp)
                                    .size(100.dp, 20.dp)
                                    .importantWithTestTag("label")
                            )
                        }
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        // Same as the regular path: touchBoundsInRoot of a clickable may extend past the
        // container's clip, and that is what gets reported.
        assertThat(nodes["button"]?.adjustedBounds)
            .isEqualTo(nodes["button"]!!.semanticsNode.touchBoundsInRoot.roundToIntRect())
        assertThat(nodes["button"]!!.visibleToUser).isTrue()
        assertThat(nodes["icon"]?.adjustedBounds).isEqualTo(IntRect(0, 90, 100, 100))
        assertThat(nodes["icon"]!!.visibleToUser).isTrue()
        assertThat(nodes["label"]?.adjustedBounds).isEqualTo(IntRect(0, 110, 100, 130))
        assertThat(nodes["label"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_offscreenGrandchildUnderVisibleChild() {
        setMergingContent {
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.size(100.dp, 50.dp))
                // Merging card at 50-150. Visible part: 50-100.
                Box(Modifier.size(100.dp).semantics(true) {}) {
                    // Partially visible intermediate node at 50-150.
                    Box(Modifier.size(100.dp).semantics { testTag = "group" }) {
                        Box(Modifier.size(100.dp, 20.dp).importantWithTestTag("visible")) // 50-70
                        Box(
                            Modifier.offset(y = 60.dp)
                                .size(100.dp, 20.dp)
                                .importantWithTestTag("offscreen") // 110-130
                        )
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["group"]?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 100))
        assertThat(nodes["visible"]?.adjustedBounds).isEqualTo(IntRect(0, 50, 100, 70))
        assertThat(nodes["offscreen"]?.adjustedBounds).isEqualTo(IntRect(0, 110, 100, 130))
        assertThat(nodes["offscreen"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleClickableMergingParent_horizontalScroll_offscreenChild() {
        setMergingContent {
            Row(Modifier.size(100.dp).horizontalScroll(rememberScrollState())) {
                Box(Modifier.size(75.dp, 100.dp))
                // Clickable merging parent at x 75-125. Visible part: 75-100.
                Box(Modifier.size(50.dp).clickable {}.testTag("button")) {
                    // x 105-125: fully offscreen.
                    Box(Modifier.offset(x = 30.dp).size(20.dp, 50.dp).importantWithTestTag("text"))
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["button"]?.adjustedBounds).isEqualTo(IntRect(75, 0, 100, 50))
        assertThat(nodes["text"]?.adjustedBounds).isEqualTo(IntRect(105, 0, 125, 50))
        assertThat(nodes["text"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleHiddenMergingParent_descendantsMarkedHidden() {
        setMergingContent {
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.size(100.dp, 75.dp))
                Box(
                    Modifier.size(50.dp)
                        .semantics(true) { hideFromAccessibility() }
                        .testTag("button")
                ) {
                    Box(Modifier.size(50.dp, 10.dp).importantWithTestTag("visible")) // 75-85
                    Box(
                        Modifier.offset(y = 30.dp)
                            .size(50.dp, 20.dp)
                            .importantWithTestTag("offscreen") // 105-125
                    )
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["button"]!!.isInMergingHiddenSubtree).isTrue()
        assertThat(nodes["visible"]!!.isInMergingHiddenSubtree).isTrue()
        assertThat(nodes["offscreen"]?.adjustedBounds).isEqualTo(IntRect(0, 105, 50, 125))
        assertThat(nodes["offscreen"]!!.isInMergingHiddenSubtree).isTrue()
    }

    @Test
    fun getSemanticNodes_mergingParentLaidOutOffscreen_touchPaddingVisible_treatedAsPartiallyVisible() {
        setMergingContent(minTouchTarget = DpSize(40.dp, 40.dp)) {
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.size(100.dp, 102.dp))
                // Clickable merging node laid out at 102-122 (fully below the container), but
                // its 40x40 touch target (92-132) reaches into the visible area.
                Box(Modifier.size(20.dp).clickable {}.testTag("button")) {
                    Box(Modifier.size(20.dp).importantWithTestTag("text"))
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        // touchBoundsInRoot is not empty, so this is the partially visible case.
        assertThat(nodes["button"]!!.visibleToUser).isTrue()
        assertThat(nodes["text"]?.adjustedBounds).isEqualTo(IntRect(0, 102, 20, 122))
        assertThat(nodes["text"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_fullyOffscreenMergingParent_childDrawnBackIntoViewport_ignored() {
        setMergingContent {
            Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.size(100.dp, 120.dp))
                // Merging parent at 120-170, fully offscreen.
                Box(Modifier.size(50.dp).semantics(true) {}.testTag("parent")) {
                    // Drawn outside of the parent, at 60-80 (inside the viewport).
                    Box(
                        Modifier.offset(y = (-60).dp)
                            .size(50.dp, 20.dp)
                            .importantWithTestTag("text")
                    )
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["parent"]).isNull()
        assertThat(nodes["text"]).isNull()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_clipToBoundsContainerAtScrollEdge_reportsOffscreenText() {
        setMergingContent(minTouchTarget = DpSize(48.dp, 48.dp)) {
            Box(Modifier.height(200.dp)) {
                // Scrolling container viewport: y 0-100.
                Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.size(100.dp, 84.dp))
                    // Merging card at y 84-164. Only its top 16dp sliver (84-100) is visible.
                    Box(
                        Modifier.size(100.dp, 80.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("card")
                    ) {
                        // Intermediate container with clipToBounds() (isImportantForBounds = false)
                        // followed by top padding matching the visible sliver, so its inner content
                        // starts right at the scrolling container's bottom edge (y = 100).
                        Column(Modifier.size(100.dp, 80.dp).clipToBounds().padding(top = 16.dp)) {
                            // Fully below the scrolling container (y 100-120).
                            BasicText("Label", Modifier.size(100.dp, 20.dp).testTag("label"))
                        }
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["card"]?.adjustedBounds).isEqualTo(IntRect(0, 84, 100, 100))
        assertWithMessage("offscreen Text inside clipToBounds container must be reported")
            .that(nodes["label"]?.adjustedBounds)
            .isEqualTo(IntRect(0, 100, 100, 120))
        assertThat(nodes["label"]!!.visibleToUser).isFalse()
    }

    @Test
    fun getSemanticNodes_partiallyVisibleMergingParent_clickableChildAtScrollEdge_reportedAsOffscreen() {
        setMergingContent(minTouchTarget = DpSize(48.dp, 48.dp)) {
            Box(Modifier.height(200.dp)) {
                // Scrolling container viewport: y 0-100.
                Column(Modifier.size(100.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.size(100.dp, 80.dp))
                    // Merging card at y 80-160. Visible part: 80-100.
                    Box(
                        Modifier.size(100.dp, 80.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("card")
                    ) {
                        // Clickable child at y 100-160 (right at the scroll edge, within the 48dp
                        // touch overhang): touchBoundsInRoot is non-empty (100-148) while
                        // clippedTouchBoundsInRoot is empty.
                        Box(
                            Modifier.offset(y = 20.dp)
                                .size(100.dp, 60.dp)
                                .clickable {}
                                .testTag("button")
                        ) {
                            BasicText("Action", Modifier.size(100.dp, 20.dp).testTag("label"))
                        }
                    }
                }
            }
        }

        val nodes = uncoveredNodesByTag()
        assertThat(nodes["card"]?.adjustedBounds).isEqualTo(IntRect(0, 80, 100, 100))
        assertThat(nodes["button"]?.adjustedBounds).isEqualTo(IntRect(0, 100, 100, 160))
        assertThat(nodes["button"]!!.visibleToUser).isFalse()
        assertThat(nodes["label"]?.adjustedBounds).isEqualTo(IntRect(0, 100, 100, 120))
        assertThat(nodes["label"]!!.visibleToUser).isFalse()
    }
}

private fun SemanticsNodeInteraction.assertDoesNotHaveProperty(property: SemanticsPropertyKey<*>) {
    assert(SemanticsMatcher.keyNotDefined(property))
}

fun SemanticsNodeInteraction.assertContentDataTypeEquals(
    expected: ContentDataType
): SemanticsNodeInteraction {
    val actual = fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDataType)
    assert(actual == expected) {
        "ContentDataType assertion failed.\nExpected: '$expected'\nActual: '$actual'"
    }
    return this
}

private val TestProperty =
    SemanticsPropertyKey<String>("TestProperty") { parent, child ->
        if (parent == null) child else "$parent, $child"
    }

internal var SemanticsPropertyReceiver.testProperty by TestProperty

@OptIn(androidx.compose.ui.platform.ExperimentalComposeUiHostApi::class)
private fun SemanticsNodeInteraction.assertUnmergedTestPropertyEquals(value: String) =
    assert(SemanticsMatcher(value) { it.unmergedConfig.getOrNull(TestProperty) == value })

internal fun SemanticsNodeInteraction.assertTestPropertyEquals(value: String) =
    assert(SemanticsMatcher.expectValue(TestProperty, value))

// Falsely mark the layout counter stable to avoid influencing recomposition behavior
@Stable private class Counter(var count: Int)

@Composable
private fun CountingLayout(modifier: Modifier, counter: Counter) {
    Layout(
        modifier = modifier,
        content = {},
        measurePolicy =
            remember {
                MeasurePolicy { _, constraints ->
                    counter.count++
                    layout(constraints.minWidth, constraints.minHeight) {}
                }
            },
    )
}

/**
 * A simple test layout that does the bare minimum required to lay out an arbitrary number of
 * children reasonably. Useful for Semantics hierarchy testing
 */
@Composable
private fun SimpleTestLayout(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(modifier = modifier, content = content) { measurables, constraints ->
        if (measurables.isEmpty()) {
            layout(constraints.minWidth, constraints.minHeight) {}
        } else {
            val placeables = measurables.map { it.measure(constraints) }
            val (width, height) =
                with(placeables.filterNotNull()) {
                    Pair(
                        max(maxByOrNull { it.width }?.width ?: 0, constraints.minWidth),
                        max(maxByOrNull { it.height }?.height ?: 0, constraints.minHeight),
                    )
                }
            layout(width, height) {
                for (placeable in placeables) {
                    placeable.placeRelative(0, 0)
                }
            }
        }
    }
}

/**
 * A simple SubComposeLayout which lays [contentOne] at [positionOne] and lays [contentTwo] at
 * [positionTwo]. [contentOne] is placed first and [contentTwo] is placed second. Therefore, the
 * semantics node for [contentOne] is before semantics node for [contentTwo] in
 * [SemanticsNode.children].
 */
@Composable
private fun SimpleSubcomposeLayout(
    modifier: Modifier = Modifier,
    contentOne: @Composable () -> Unit,
    positionOne: Offset,
    contentTwo: @Composable () -> Unit,
    positionTwo: Offset,
) {
    SubcomposeLayout(modifier) { constraints ->
        val layoutWidth = constraints.maxWidth
        val layoutHeight = constraints.maxHeight

        val looseConstraints = constraints.copyMaxDimensions()

        layout(layoutWidth, layoutHeight) {
            val placeablesOne =
                subcompose(TestSlot.First, contentOne).fastMap { it.measure(looseConstraints) }

            val placeablesTwo =
                subcompose(TestSlot.Second, contentTwo).fastMap { it.measure(looseConstraints) }

            // Placing to control drawing order to match default elevation of each placeable
            placeablesOne.fastForEach { it.place(positionOne.x.toInt(), positionOne.y.toInt()) }
            placeablesTwo.fastForEach { it.place(positionTwo.x.toInt(), positionTwo.y.toInt()) }
        }
    }
}

private enum class TestSlot {
    First,
    Second,
}

internal fun SemanticsMod(
    mergeDescendants: Boolean = false,
    properties: SemanticsPropertyReceiver.() -> Unit,
): CoreSemanticsModifierNode {
    return CoreSemanticsModifierNode(
        mergeDescendants = mergeDescendants,
        isClearingSemantics = false,
        properties = properties,
    )
}

internal fun Modifier.elementFor(node: Modifier.Node): Modifier {
    return this then NodeElement(node)
}

internal data class NodeElement(val node: Modifier.Node) : ModifierNodeElement<Modifier.Node>() {
    override fun create(): Modifier.Node = node

    override fun update(node: Modifier.Node) {}
}

private fun Modifier.importantWithTestTag(tag: String) =
    this.then(
        Modifier.semantics {
            testTag = tag
            text = AnnotatedString(tag) // adding this just to make node important for a11y
        }
    )
