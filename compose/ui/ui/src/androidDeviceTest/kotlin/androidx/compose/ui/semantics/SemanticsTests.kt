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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.zIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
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
                Column(
                    Modifier.height(100.dp).verticalScroll(rememberScrollState())
                ) { // scrolling container
                    Box(Modifier.size(200.dp).semantics(true) {}) { // merging parent
                        Box(
                            Modifier.size(20.dp).offset(10.dp, 90.dp).clickable {}.testTag("child1")
                        )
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
