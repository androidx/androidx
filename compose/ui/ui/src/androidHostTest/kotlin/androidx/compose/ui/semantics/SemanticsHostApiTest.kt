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

package androidx.compose.ui.semantics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.MutableRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.calculateOuterBoundsInRoot
import androidx.compose.ui.layout.isTransparent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.offset
import androidx.compose.ui.zIndex
import androidx.core.view.ViewCompat
import com.google.common.truth.Truth.assertThat
import kotlin.math.min
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Tests for the semantics and [LayoutInfo] queries exposed for [ExperimentalComposeUiHostApi]. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 29)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalComposeUiHostApi::class)
class SemanticsHostApiTest {

    @get:Rule val rule = createComposeRule()

    private lateinit var view: AndroidComposeView

    private val semanticsOwner: SemanticsOwner
        get() = view.semanticsOwner

    private fun setContent(content: @Composable () -> Unit) {
        rule.setContent {
            view = LocalView.current as AndroidComposeView
            Root(content)
        }
    }

    private fun node(tag: String): SemanticsNode =
        rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    @Test
    fun placeOrderAndZIndex() {
        setContent {
            Box(Modifier.testTag("parent"), size = 30) {
                Box(Modifier.testTag("a"))
                Box(Modifier.testTag("b").zIndex(2f))
            }
            NotPlacingBox(Modifier.testTag("notPlacing")) { Box(Modifier.testTag("unplaced")) }
        }

        rule.runOnIdle {
            assertThat(node("a").layoutInfo.placeOrder).isEqualTo(0)
            assertThat(node("b").layoutInfo.placeOrder).isEqualTo(1)
            assertThat(node("a").layoutInfo.zIndex).isEqualTo(0f)
            assertThat(node("b").layoutInfo.zIndex).isEqualTo(2f)
            val unplaced = node("notPlacing").children.single()
            assertThat(unplaced.layoutInfo.isPlaced).isFalse()
            assertThat(unplaced.layoutInfo.placeOrder).isEqualTo(LayoutInfo.NotPlacedPlaceOrder)
        }
    }

    @Test
    fun propertyQueries_unmergedAndMerged() {
        setContent {
            Box(
                Modifier.testTag("merging").semantics(mergeDescendants = true) {
                    contentDescription = "parent"
                }
            ) {
                Box(
                    Modifier.testTag("child").semantics {
                        this[ExtraKey] = "value"
                        stateDescription = "state"
                    }
                )
            }
        }

        rule.runOnIdle {
            val merging = node("merging")
            val unmerged = merging.unmergedConfig
            val merged = merging.mergedConfig

            assertThat(
                    unmerged.anyProperty { key, _ -> key == SemanticsProperties.ContentDescription }
                )
                .isTrue()
            assertThat(
                    unmerged.anyProperty { key, _ -> key == SemanticsProperties.StateDescription }
                )
                .isFalse()
            val unmergedKeys = mutableSetOf<SemanticsPropertyKey<*>>()
            unmerged.forEachProperty { key, _ -> unmergedKeys += key }
            assertThat(unmergedKeys)
                .containsExactly(
                    SemanticsProperties.ContentDescription,
                    SemanticsProperties.TestTag,
                )
            assertThat(unmerged.accessibilityExtraKeys).isEmpty()
            assertThat(unmerged.isMergingSemanticsOfDescendants).isTrue()
            // The unmerged tree never merges, even though the configuration declares merging.
            assertThat(merging.isMergingSemanticsOfDescendants).isFalse()

            assertThat(merged.getOrNull(SemanticsProperties.StateDescription)).isEqualTo("state")
            assertThat(merged.getOrNull(ExtraKey)).isEqualTo("value")
            assertThat(merged.accessibilityExtraKeys).containsExactly(ExtraKey)
            assertThat(merged.hasKeysMissingFrom(unmerged)).isTrue()
            assertThat(unmerged.hasKeysMissingFrom(merged)).isFalse()

            val child = node("child")
            assertThat(child.unmergedConfig.accessibilityExtraKeys).containsExactly(ExtraKey)
            val copy = (child.unmergedConfig as SemanticsConfiguration).copy()
            assertThat(copy.accessibilityExtraKeys).containsExactly(ExtraKey)
            assertThat(ExtraKey.accessibilityExtraKey).isEqualTo("test.extra")
        }
    }

    @Test
    fun getMergedOrNullAndForEachMergedProperty_matchMergedConfig() {
        var state by mutableStateOf("first")
        setContent {
            Box(
                Modifier.testTag("merging").semantics(mergeDescendants = true) {
                    contentDescription = "parent"
                }
            ) {
                Box(
                    Modifier.semantics {
                        contentDescription = "child"
                        stateDescription = state
                    }
                )
                // Nested merging nodes are not merged into their ancestor.
                Box(Modifier.semantics(mergeDescendants = true) { paneTitle = "nested" })
                // Descendants of a clearing node are not merged.
                Box(Modifier.clearAndSetSemantics {}) {
                    Box(Modifier.semantics { heading() })
                }
            }
        }

        val merging = rule.runOnIdle { node("merging") }
        rule.runOnIdle {
            val merged = merging.mergedConfig
            assertThat(merging.getMergedOrNull(SemanticsProperties.ContentDescription))
                .isEqualTo(merged.getOrNull(SemanticsProperties.ContentDescription))
            assertThat(merging.getMergedOrNull(SemanticsProperties.ContentDescription))
                .containsExactly("parent", "child")
                .inOrder()
            assertThat(merging.getMergedOrNull(SemanticsProperties.StateDescription))
                .isEqualTo("first")
            assertThat(merging.getMergedOrNull(SemanticsProperties.PaneTitle)).isNull()
            assertThat(merging.getMergedOrNull(SemanticsProperties.Heading)).isNull()
            assertThat(SemanticsProperties.PaneTitle in merged).isFalse()

            val visited = mutableListOf<SemanticsPropertyKey<*>>()
            merging.forEachMergedProperty { key, _ -> visited += key }
            assertThat(visited)
                .containsAtLeast(
                    SemanticsProperties.ContentDescription,
                    SemanticsProperties.StateDescription,
                )
            assertThat(visited).doesNotContain(SemanticsProperties.PaneTitle)
            assertThat(visited).doesNotContain(SemanticsProperties.Heading)

            var count = 0
            assertThat(
                    merging.anyMergedProperty { _, _ ->
                        count++
                        true
                    }
                )
                .isTrue()
            assertThat(count).isEqualTo(1)
            assertThat(
                    merging.anyMergedProperty { key, _ ->
                        key == SemanticsProperties.StateDescription
                    }
                )
                .isTrue()
            assertThat(merging.anyMergedProperty { key, _ -> key == SemanticsProperties.PaneTitle })
                .isFalse()
        }

        rule.runOnIdle { state = "second" }

        rule.runOnIdle {
            // mergedConfig isn't cached on the node.
            assertThat(merging.mergedConfig.getOrNull(SemanticsProperties.StateDescription))
                .isEqualTo("second")
            assertThat(merging.getMergedOrNull(SemanticsProperties.StateDescription))
                .isEqualTo("second")
        }
    }

    @Test
    fun accessibilityChildren_fakeNodesClearAndSetAndLinkMarkers() {
        setContent {
            Box(
                Modifier.testTag("button").semantics(mergeDescendants = true) {
                    contentDescription = "desc"
                    role = Role.Button
                }
            ) {
                Box(Modifier.testTag("child").semantics { stateDescription = "s" })
                Box(Modifier.semantics { this[SemanticsProperties.LinkTestMarker] = Unit })
            }
            Box(Modifier.testTag("cleared").clearAndSetSemantics { contentDescription = "c" }) {
                Box(Modifier.semantics { contentDescription = "hidden" })
            }
        }

        rule.runOnIdle {
            val button = node("button")
            val children = mutableListOf<SemanticsNode>()
            button.collectAccessibilityChildren(children)
            assertThat(children.map { it.id })
                .containsExactly(
                    button.id + ContentDescriptionFakeNodeIdOffset,
                    node("child").id,
                    button.id + RoleFakeNodeIdOffset,
                )
                .inOrder()

            val visited = mutableListOf<Int>()
            button.forEachAccessibilityChild { visited += it.id }
            assertThat(visited).isEqualTo(children.map { it.id })
            assertThat(button.hasAccessibilityChild()).isTrue()
            assertThat(node("child").hasAccessibilityChild()).isFalse()

            // Appends without disturbing existing entries.
            val withExisting = mutableListOf(node("child"))
            button.collectAccessibilityChildren(withExisting)
            assertThat(withExisting.map { it.id }).isEqualTo(listOf(node("child").id) + visited)

            val cleared = node("cleared")
            val clearedChildren = mutableListOf<SemanticsNode>()
            cleared.collectAccessibilityChildren(clearedChildren)
            assertThat(clearedChildren).isEmpty()
            assertThat(cleared.hasAccessibilityChild()).isFalse()
            assertThat(cleared.children).hasSize(1)

            // Fake nodes use the bounds of the node that owns them.
            val fake = children.first()
            assertThat(fake.touchBoundsInRoot).isEqualTo(button.touchBoundsInRoot)
        }
    }

    @Test
    fun forEachSemanticsAncestor_nearestFirst_fakeNodeVisitsOwnerFirst() {
        setContent {
            Box(Modifier.testTag("outer").semantics { contentDescription = "outer" }) {
                Box(Modifier) {
                    Box(
                        Modifier.testTag("button").semantics(mergeDescendants = true) {
                            contentDescription = "desc"
                        }
                    ) {
                        Box(Modifier.testTag("child").semantics { stateDescription = "s" })
                    }
                }
            }
        }

        rule.runOnIdle {
            val button = node("button")
            val outerId = node("outer").id
            val childAncestors = mutableListOf<Int>()
            node("child").forEachSemanticsAncestor { layoutInfo, _ ->
                childAncestors += layoutInfo.semanticsId
                false
            }
            assertThat(childAncestors.take(2)).containsExactly(button.id, outerId).inOrder()
            assertThat(node("child").forEachSemanticsAncestor { _, _ -> false }).isNull()

            val children = mutableListOf<SemanticsNode>()
            button.collectAccessibilityChildren(children)
            val fake = children.first { it.isFake }
            var firstMerges = false
            val first = fake.forEachSemanticsAncestor { _, config ->
                firstMerges = config.isMergingSemanticsOfDescendants
                true
            }
            assertThat(first?.semanticsId).isEqualTo(button.id)
            assertThat(firstMerges).isTrue()
        }
    }

    @Test
    fun boundsQueries() {
        setContent {
            Box(Modifier.pad(5).testTag("parent"), size = 40) {
                Box(Modifier.pad(3).testTag("child"), size = 10)
                Box(
                    Modifier.pad(3).semantics { shape = RectangleShape }.testTag("shape"),
                    size = 10,
                )
                Box(
                    Modifier.pad(3)
                        .semantics {
                            // A new instance per application can't be matched to its modifier.
                            shape = NewInstanceShape()
                        }
                        .testTag("unmatchedShape"),
                    size = 10,
                )
            }
        }

        rule.runOnIdle {
            val rect = MutableRect(-1f, -1f, -1f, -1f)
            node("child").calculateBoundsInParent(rect)
            assertThat(rect.toRect()).isEqualTo(Rect(3f, 3f, 13f, 13f))

            node("child").layoutInfo.calculateOuterBoundsInRoot(rect)
            assertThat(rect.toRect()).isEqualTo(Rect(5f, 5f, 21f, 21f))

            assertThat(node("shape").calculateShapeBoundsInRoot(rect)).isTrue()
            assertThat(rect.toRect()).isEqualTo(Rect(8f, 8f, 18f, 18f))

            assertThat(node("unmatchedShape").calculateShapeBoundsInRoot(rect)).isTrue()
            assertThat(rect.toRect()).isEqualTo(Rect(5f, 5f, 21f, 21f))

            assertThat(node("child").calculateShapeBoundsInRoot(rect)).isFalse()
            assertThat(rect.toRect()).isEqualTo(Rect.Zero)
        }
    }

    @Test
    fun localBoundingBoxOf_emptyAncestorBounds_keepsOffset() {
        lateinit var parentCoordinates: LayoutCoordinates
        lateinit var childCoordinates: LayoutCoordinates
        setContent {
            Layout(
                content = { Box(Modifier.onPlaced { childCoordinates = it }, size = 5) },
                modifier = Modifier.onPlaced { parentCoordinates = it },
            ) { measurables, _ ->
                val placeable = measurables.single().measure(Constraints())
                layout(10, 0) { placeable.place(3, 4) }
            }
        }

        rule.runOnIdle {
            assertThat(childCoordinates.localBoundingBoxOf(parentCoordinates, clipBounds = false))
                .isEqualTo(Rect(-3f, -4f, 7f, -4f))
        }
    }

    @Test
    fun visibilityQueries() {
        setContent {
            Box(Modifier.alpha(0f)) {
                Box(Modifier.testTag("transparent").semantics { contentDescription = "t" })
            }
            Box(Modifier.testTag("visible").semantics { contentDescription = "v" })
            Box(Modifier.testTag("hidden").semantics { hideFromAccessibility() })
            Box(Modifier.testTag("tagOnly"))
            Box(
                Modifier.testTag("link").semantics {
                    contentDescription = "l"
                    this[SemanticsProperties.LinkTestMarker] = Unit
                }
            )
            Box(
                Modifier.testTag("autofillAndInputText").semantics {
                    inputText = AnnotatedString("raw")
                    onFillData { true }
                    @Suppress("DEPRECATION") onAutofillText { true }
                    contentType = ContentType.Username
                    contentDataType = ContentDataType.Text
                    fillableData = checkNotNull(FillableData.createFromText("raw"))
                }
            )
        }

        rule.runOnIdle {
            assertThat(node("transparent").layoutInfo.isTransparent).isTrue()
            assertThat(node("transparent").isHidden).isTrue()
            assertThat(node("transparent").isImportantForAccessibility).isFalse()
            assertThat(node("visible").layoutInfo.isTransparent).isFalse()
            assertThat(node("visible").isHidden).isFalse()
            assertThat(node("visible").isImportantForAccessibility).isTrue()
            assertThat(node("hidden").isHidden).isTrue()
            assertThat(node("hidden").isImportantForAccessibility).isFalse()
            assertThat(node("tagOnly").isImportantForAccessibility).isFalse()
            assertThat(node("link").isImportantForAccessibility).isFalse()
            assertThat(node("autofillAndInputText").isImportantForAccessibility).isFalse()
        }
    }

    @Test
    fun hitTest_topMostFirst_earlyExit_lookups() {
        setContent {
            // Semantics hit testing doesn't continue into siblings below a hit, so nest them.
            Box(Modifier.testTag("bottom").semantics { contentDescription = "b" }, size = 200) {
                Box(Modifier.testTag("top").semantics { contentDescription = "t" }, size = 10)
            }
        }

        rule.runOnIdle {
            val bottomId = node("bottom").id
            val topId = node("top").id

            val hits = mutableListOf<Int>()
            semanticsOwner.hitTest(Offset(5f, 5f)) {
                hits += it.semanticsId
                false
            }
            assertThat(hits.take(2)).containsExactly(topId, bottomId).inOrder()
            assertThat(semanticsOwner.hitTest(Offset(150f, 150f)) { true }?.semanticsId)
                .isEqualTo(bottomId)

            var count = 0
            val firstHit =
                semanticsOwner.hitTest(Offset(5f, 5f)) {
                    count++
                    true
                }
            assertThat(count).isEqualTo(1)
            assertThat(semanticsOwner.hitTest(Offset(5f, 5f)) { false }).isNull()
            assertThat(firstHit?.semanticsId).isEqualTo(topId)
            assertThat(
                    firstHit
                        ?.semanticsConfiguration
                        ?.getOrNull(SemanticsProperties.ContentDescription)
                )
                .containsExactly("t")

            assertThat(semanticsOwner[topId]?.id).isEqualTo(topId)
            assertThat(semanticsOwner[topId]?.mergingEnabled).isFalse()
            assertThat(semanticsOwner.getLayoutInfo(topId)?.semanticsId).isEqualTo(topId)
            assertThat(semanticsOwner[Int.MAX_VALUE - 1]).isNull()
            assertThat(semanticsOwner.getLayoutInfo(Int.MAX_VALUE - 1)).isNull()
        }
    }

    @Test
    fun hitTest_inlineLinkMarker_returnsTextNode() {
        setContent {
            Box(Modifier.testTag("text").semantics { contentDescription = "text" }, size = 20) {
                Box(
                    Modifier.semantics { this[SemanticsProperties.LinkTestMarker] = Unit },
                    size = 20,
                )
            }
        }

        rule.runOnIdle {
            assertThat(semanticsOwner.hitTest(Offset(5f, 5f)) { true }?.semanticsId)
                .isEqualTo(node("text").id)
        }
    }

    @Test
    fun forEachUncoveredSemanticsNode_prunesCoveredNodes() {
        setContent {
            Box(Modifier.testTag("covered").semantics { contentDescription = "c" }, size = 10)
            Box(Modifier.testTag("cover").semantics { contentDescription = "x" }, size = 20)
        }

        rule.runOnIdle {
            val rootId = semanticsOwner.unmergedRootSemanticsNode.id
            val visited = mutableMapOf<Int, Rect>()
            semanticsOwner.forEachUncoveredSemanticsNode { node, left, top, right, bottom, _ ->
                visited[node.id] =
                    Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
            }
            assertThat(visited).containsKey(rootId)
            assertThat(visited[node("cover").id]).isEqualTo(Rect(0f, 0f, 20f, 20f))
            assertThat(visited).doesNotContainKey(node("covered").id)

            val map = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(-1) { false }
            assertThat(map.containsKey(-1)).isTrue()
            assertThat(map.containsKey(rootId)).isFalse()
            assertThat(map.containsKey(node("cover").id)).isTrue()
        }
    }

    @Test
    fun accessibilityDelegate_fakeNodesAreNotScreenReaderFocusable() {
        setContent {
            Box(
                Modifier.testTag("image").semantics(mergeDescendants = true) {
                    role = Role.Image
                    contentDescription = "image"
                }
            ) {
                Box(Modifier.semantics { contentDescription = "child" })
            }
        }

        val delegate =
            ViewCompat.getAccessibilityDelegate(view)
                as AndroidComposeViewAccessibilityDelegateCompat
        delegate.accessibilityForceEnabledForTesting = true
        val imageId = rule.runOnIdle { node("image").id }
        rule.runOnIdle {
            val provider = delegate.getAccessibilityNodeProvider(view)
            val roleFake = provider.createAccessibilityNodeInfo(imageId + RoleFakeNodeIdOffset)!!
            val contentDescriptionFake =
                provider.createAccessibilityNodeInfo(imageId + ContentDescriptionFakeNodeIdOffset)!!
            assertThat(roleFake.isScreenReaderFocusable).isFalse()
            assertThat(contentDescriptionFake.isScreenReaderFocusable).isFalse()
            assertThat(roleFake.className?.toString()).isEqualTo("android.view.View")
        }
    }

    /**
     * Checks synthetic fake `SemanticsNode` properties (for `Role` and `contentDescription`) and
     * verifies their `layoutInfo` is lazily created, cached, and leaves `parent` intact.
     */
    @Test
    fun fakeNodes_propertiesAndLazyLayoutInfo() {
        setContent {
            Box(Modifier.alpha(0.5f), size = 30) {
                Box(
                    Modifier.testTag("btn")
                        .pointerInput(Unit) {}
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = "cd"
                        },
                    size = 20,
                ) {
                    Box(Modifier.testTag("child").semantics { stateDescription = "s" }, size = 10)
                }
            }
        }

        rule.runOnIdle {
            val btn = node("btn")
            val children = mutableListOf<SemanticsNode>()
            btn.collectAccessibilityChildren(children)
            val cdFake = children.first { it.id == btn.id + ContentDescriptionFakeNodeIdOffset }
            val roleFake = children.first { it.id == btn.id + RoleFakeNodeIdOffset }

            for (fake in listOf(cdFake, roleFake)) {
                assertThat(fake.isFake).isTrue()
                assertThat(fake.root).isNull()
                assertThat(fake.computeEffectiveAlpha()).isEqualTo(1f)
                assertThat(fake.parent?.id).isEqualTo(btn.id)

                val firstLayoutInfo = fake.layoutInfo
                assertThat(firstLayoutInfo.semanticsId).isEqualTo(fake.id)
                assertThat(firstLayoutInfo.isPlaced).isFalse()
                assertThat(firstLayoutInfo.zIndex).isEqualTo(0f)
                assertThat(firstLayoutInfo.placeOrder).isEqualTo(LayoutInfo.NotPlacedPlaceOrder)
                assertThat(fake.layoutInfo).isSameInstanceAs(firstLayoutInfo)
                // Parent remains intact after layoutInfo is accessed.
                assertThat(fake.parent?.id).isEqualTo(btn.id)

                assertThat(fake.children).isEmpty()
                assertThat(fake.replacedChildren).isEmpty()
                assertThat(fake.hasAccessibilityChild()).isFalse()

                val mergedCopy = fake.copyWithMergingEnabled()
                assertThat(mergedCopy.id).isEqualTo(fake.id)
                assertThat(mergedCopy.mergingEnabled).isTrue()
            }

            assertThat(cdFake.isImportantForAccessibility).isTrue()
            assertThat(roleFake.isImportantForAccessibility).isTrue()
        }
    }

    /**
     * Checks that `getAllUncoveredSemanticsNodesToMap` includes fake nodes on visible merging
     * buttons as well as nodes inside `hideFromAccessibility()` subtrees.
     */
    @Test
    fun uncoveredSemanticsNodes_includesFakeNodesAndHiddenSubtree() {
        setContent {
            Box(
                Modifier.testTag("btn").semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = "cd"
                },
                size = 20,
            ) {
                Box(Modifier.testTag("child").semantics { stateDescription = "s" }, size = 10)
            }
            Box(
                Modifier.testTag("hiddenBtn").semantics(mergeDescendants = true) {
                    hideFromAccessibility()
                    role = Role.Button
                    contentDescription = "hidden"
                },
                size = 20,
            ) {
                Box(
                    Modifier.testTag("hiddenChild").semantics { stateDescription = "hs" },
                    size = 10,
                )
            }
        }

        rule.runOnIdle {
            val btn = node("btn")
            val hiddenBtn = node("hiddenBtn")
            val hiddenChild = node("hiddenChild")

            val hiddenFlags = mutableMapOf<Int, Boolean>()
            semanticsOwner.forEachUncoveredSemanticsNode {
                node,
                _,
                _,
                _,
                _,
                isInMergingHiddenSubtree ->
                hiddenFlags[node.id] = isInMergingHiddenSubtree
            }

            assertThat(hiddenFlags[btn.id]).isFalse()
            assertThat(hiddenFlags[btn.id + ContentDescriptionFakeNodeIdOffset]).isFalse()
            assertThat(hiddenFlags[btn.id + RoleFakeNodeIdOffset]).isFalse()
            assertThat(hiddenFlags[hiddenBtn.id]).isTrue()
            assertThat(hiddenFlags[hiddenChild.id]).isTrue()
            assertThat(hiddenFlags[hiddenBtn.id + ContentDescriptionFakeNodeIdOffset]).isTrue()
            assertThat(hiddenFlags[hiddenBtn.id + RoleFakeNodeIdOffset]).isTrue()

            val map = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(-1) { false }
            assertThat(map.containsKey(btn.id + ContentDescriptionFakeNodeIdOffset)).isTrue()
            assertThat(map.containsKey(btn.id + RoleFakeNodeIdOffset)).isTrue()
            assertThat(map.containsKey(hiddenBtn.id + ContentDescriptionFakeNodeIdOffset)).isTrue()
        }
    }

    /**
     * Checks how merged semantics traversal handles `zIndex` ordering, non-semantics wrapper
     * containers, `clearAndSetSemantics`, nested `mergeDescendants`, and `LinkTestMarker`.
     */
    @Test
    fun mergedTreeTraversal_zOrder_nonSemanticsContainers_clearingAndNestedMerging() {
        setContent {
            Box(
                Modifier.testTag("merging").semantics(mergeDescendants = true) {
                    contentDescription = "p"
                },
                size = 50,
            ) {
                Box(Modifier.zIndex(2f), size = 10) {
                    Box(Modifier.testTag("secondByZ").semantics { contentDescription = "z2" })
                }
                Box(Modifier.zIndex(1f), size = 10) {
                    Box(Modifier.testTag("firstByZ").semantics { contentDescription = "z1" })
                }
                Box(
                    Modifier.testTag("nestedMerging").semantics(mergeDescendants = true) {
                        contentDescription = "nested"
                    }
                ) {
                    Box(Modifier.testTag("nestedChild").semantics { stateDescription = "ns" })
                }
                Box(Modifier.testTag("cleared").clearAndSetSemantics { contentDescription = "c" }) {
                    Box(Modifier.testTag("clearedChild").semantics { stateDescription = "cs" })
                }
                Box(
                    Modifier.testTag("link").semantics(mergeDescendants = true) {
                        this[SemanticsProperties.LinkTestMarker] = Unit
                    }
                )
            }
        }

        rule.runOnIdle {
            val merging = node("merging")
            assertThat(merging.getMergedOrNull(SemanticsProperties.ContentDescription))
                .containsExactly("p", "c", "z1", "z2")
                .inOrder()
            assertThat(merging.mergedConfig.getOrNull(SemanticsProperties.ContentDescription))
                .containsExactly("p", "c", "z1", "z2")
                .inOrder()

            val mergedNode = merging.copyWithMergingEnabled()
            val a11yChildren = mutableListOf<Int>()
            mergedNode.forEachAccessibilityChild { a11yChildren += it.id }
            assertThat(a11yChildren).containsExactly(node("nestedMerging").id)

            assertThat(mergedNode.replacedChildren.map { it.id })
                .containsExactly(node("nestedMerging").id, node("link").id)

            val allMerged = semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            assertThat(allMerged.map { it.id }.distinct().size).isEqualTo(allMerged.size)
            assertThat(allMerged.map { it.id }).contains(node("nestedMerging").id)
            assertThat(allMerged.map { it.id }).doesNotContain(node("nestedChild").id)
            assertThat(allMerged.map { it.id }).doesNotContain(node("clearedChild").id)

            val allUnmerged = semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            assertThat(allUnmerged.map { it.id }.distinct().size).isEqualTo(allUnmerged.size)
            assertThat(allUnmerged.map { it.id })
                .containsAtLeast(
                    node("firstByZ").id,
                    node("secondByZ").id,
                    node("nestedChild").id,
                    node("clearedChild").id,
                )
        }
    }

    /**
     * Checks that deactivated nodes in `ReusableContentHost` are excluded by
     * `getAllSemanticsNodes(..., skipDeactivatedNodes = true)` and included when `false`.
     */
    @Test
    fun reusableContentHost_deactivatedNodes_excludedFromSemanticsAndIncludedWhenRequested() {
        var active by mutableStateOf(true)
        setContent {
            ReusableContentHost(active = active) {
                Box(Modifier.testTag("slotA").semantics { contentDescription = "slotA" })
            }
        }

        val initialId = rule.runOnIdle { node("slotA").id }

        // Deactivate slotA (retained in reuse pool).
        rule.runOnIdle { active = false }

        rule.runOnIdle {
            val activeIds =
                semanticsOwner
                    .getAllSemanticsNodes(mergingEnabled = false, skipDeactivatedNodes = true)
                    .map { it.id }
            val allIdsIncludingDeactivated =
                semanticsOwner
                    .getAllSemanticsNodes(mergingEnabled = false, skipDeactivatedNodes = false)
                    .map { it.id }
            assertThat(activeIds).doesNotContain(initialId)
            assertThat(allIdsIncludingDeactivated).contains(initialId)
            assertThat(semanticsOwner[initialId]?.layoutInfo?.isDeactivated).isTrue()
        }

        // Reactivate the slot.
        rule.runOnIdle { active = true }

        rule.runOnIdle {
            val reactivated = node("slotA")
            val activeIds =
                semanticsOwner
                    .getAllSemanticsNodes(mergingEnabled = false, skipDeactivatedNodes = true)
                    .map { it.id }
            assertThat(activeIds).contains(reactivated.id)
            assertThat(reactivated.layoutInfo.isDeactivated).isFalse()
        }
    }

    /**
     * Checks that when a `LayoutNode` has multiple `semantics` modifiers separated by padding,
     * bounds and alignment lines use the merging modifier if present, otherwise the outermost one.
     */
    @Test
    fun boundsResolution_multipleSemanticsModifiers_prefersMergingForBoundsAndAlignmentLines() {
        val customLine = HorizontalAlignmentLine(::min)
        setContent {
            // Total size = 22x22: outer pad(2) -> 18x18 (offset 2), inner pad(4) -> 10x10 (offset
            // 6).
            AlignmentLineBox(
                line = customLine,
                linePos = 7,
                modifier =
                    Modifier.pad(2)
                        .semantics { contentDescription = "outer" }
                        .pad(4)
                        .semantics(mergeDescendants = true) { stateDescription = "inner" }
                        .testTag("mergingMulti"),
                size = 10,
            )
            AlignmentLineBox(
                line = customLine,
                linePos = 7,
                modifier =
                    Modifier.pad(2)
                        .semantics { contentDescription = "outer" }
                        .pad(4)
                        .semantics { stateDescription = "inner" }
                        .testTag("nonMergingMulti"),
                size = 10,
            )
        }

        rule.runOnIdle {
            val mergingMulti = node("mergingMulti")
            assertThat(mergingMulti.boundsInRoot).isEqualTo(Rect(6f, 6f, 16f, 16f))
            assertThat(mergingMulti.touchBoundsInRoot).isEqualTo(Rect(6f, 6f, 16f, 16f))
            assertThat(mergingMulti.getAlignmentLinePosition(customLine)).isEqualTo(7)

            val nonMergingMulti = node("nonMergingMulti")
            assertThat(nonMergingMulti.boundsInRoot).isEqualTo(Rect(2f, 2f, 20f, 20f))
            assertThat(nonMergingMulti.touchBoundsInRoot).isEqualTo(Rect(2f, 2f, 20f, 20f))
        }
    }

    /**
     * Checks that a [SemanticsNode] kept across a `mergeDescendants` change resolves its bounds
     * from the layout's current configuration, so it agrees with a newly fetched node.
     */
    @Test
    fun boundsResolution_nodeKeptAcrossMergeDescendantsChange_matchesNewNode() {
        var merge by mutableStateOf(false)
        setContent {
            // Total size = 18x18: pad(4) -> 10x10 (offset 4).
            Box(
                Modifier.testTag("box")
                    .semantics { contentDescription = "outer" }
                    .pad(4)
                    .semantics(mergeDescendants = merge) {},
                size = 10,
            )
        }

        val keptWhileNotMerging = rule.runOnIdle { node("box") }
        rule.runOnIdle {
            assertThat(keptWhileNotMerging.boundsInRoot).isEqualTo(Rect(0f, 0f, 18f, 18f))
        }

        merge = true
        val keptWhileMerging = rule.runOnIdle {
            val newNode = node("box")
            assertThat(newNode.boundsInRoot).isEqualTo(Rect(4f, 4f, 14f, 14f))
            assertThat(keptWhileNotMerging.boundsInRoot).isEqualTo(newNode.boundsInRoot)
            assertThat(keptWhileNotMerging.touchBoundsInRoot).isEqualTo(newNode.touchBoundsInRoot)
            assertThat(keptWhileNotMerging.size).isEqualTo(newNode.size)
            newNode
        }

        merge = false
        rule.runOnIdle {
            val newNode = node("box")
            assertThat(newNode.boundsInRoot).isEqualTo(Rect(0f, 0f, 18f, 18f))
            assertThat(keptWhileMerging.boundsInRoot).isEqualTo(newNode.boundsInRoot)
            assertThat(keptWhileMerging.touchBoundsInRoot).isEqualTo(newNode.touchBoundsInRoot)
            assertThat(keptWhileMerging.size).isEqualTo(newNode.size)
        }
    }

    /**
     * Checks that `forEachSemanticsAncestor` walks past intermediate nodes without semantics to
     * find a scrollable ancestor (`verticalScrollAxisRange`).
     */
    @Test
    fun scrollableParent_resolvedAcrossNonSemanticsAncestors() {
        setContent {
            Box(
                Modifier.testTag("scroller").semantics {
                    verticalScrollAxisRange = ScrollAxisRange(value = { 0f }, maxValue = { 100f })
                },
                size = 20,
            ) {
                Box(Modifier, size = 20) {
                    Box(
                        Modifier.testTag("item").semantics { contentDescription = "item" },
                        size = 20,
                    )
                }
            }
        }

        rule.runOnIdle {
            val scrollerId = node("scroller").id
            val item = node("item")
            val found = item.forEachSemanticsAncestor { _, config ->
                config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
            }
            assertThat(found?.semanticsId).isEqualTo(scrollerId)
        }
    }

    /**
     * Verifies that [SemanticsOwner.forEachUncoveredSemanticsNode] produces identical uncovered
     * nodes and bounds under [BandedSemanticsRegion] and legacy `android.graphics.Region` across a
     * tiled grid, center donut modal, top-right L-cutout overlay, and clipped scrollable merging
     * item with an offscreen child.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun forEachUncoveredSemanticsNode_bandedRegionMatchesLegacyAcrossOverlaysAndClippedScroll() {
        setContent {
            PlacedRect(x = 0, y = 0, width = 200, height = 200) {
                for (row in 0 until 4) {
                    for (col in 0 until 4) {
                        val idx = row * 4 + col
                        PlacedRect(
                            x = col * 50,
                            y = row * 50,
                            width = 50,
                            height = 50,
                            modifier =
                                Modifier.testTag("tile_$idx").semantics {
                                    contentDescription = "tile $idx"
                                },
                        )
                    }
                }

                // Clipped scrollable container with a partially-offscreen merging parent whose
                // second child sits completely offscreen.
                PlacedRect(
                    x = 0,
                    y = 120,
                    width = 100,
                    height = 80,
                    modifier =
                        Modifier.clipToBounds().semantics {
                            verticalScrollAxisRange =
                                ScrollAxisRange(value = { 0f }, maxValue = { 100f })
                        },
                ) {
                    PlacedRect(
                        x = 0,
                        y = 0,
                        width = 100,
                        height = 140,
                        modifier =
                            Modifier.testTag("merging_scroll_item").semantics(
                                mergeDescendants = true
                            ) {},
                    ) {
                        PlacedRect(
                            x = 0,
                            y = 0,
                            width = 100,
                            height = 60,
                            modifier =
                                Modifier.testTag("visible_child").semantics {
                                    contentDescription = "visible child"
                                },
                        )
                        PlacedRect(
                            x = 0,
                            y = 90,
                            width = 100,
                            height = 50,
                            modifier =
                                Modifier.testTag("offscreen_child").semantics {
                                    contentDescription = "offscreen child"
                                },
                        )
                    }
                }

                // Center donut modal covering center tiles and partially clipping neighbors.
                PlacedRect(
                    x = 60,
                    y = 60,
                    width = 80,
                    height = 80,
                    modifier =
                        Modifier.testTag("center_donut").semantics {
                            contentDescription = "center modal"
                        },
                )

                // Top-right L-cutout corner overlay.
                PlacedRect(
                    x = 120,
                    y = 0,
                    width = 80,
                    height = 70,
                    modifier =
                        Modifier.testTag("corner_l_cut").semantics {
                            contentDescription = "corner overlay"
                        },
                )
            }
        }

        rule.runOnIdle {
            val previousFlag = AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled
            try {
                fun collect(useBanded: Boolean): List<UncoveredSnapshot> {
                    AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = useBanded
                    val result = ArrayList<UncoveredSnapshot>()
                    semanticsOwner.forEachUncoveredSemanticsNode { node, l, t, r, b, isHidden ->
                        result.add(
                            UncoveredSnapshot(
                                id = node.id,
                                testTag = node.config.getOrNull(SemanticsProperties.TestTag),
                                left = l,
                                top = t,
                                right = r,
                                bottom = b,
                                isInMergingHiddenSubtree = isHidden,
                            )
                        )
                    }
                    return result
                }

                val legacyNodes = collect(useBanded = false)
                val bandedNodes = collect(useBanded = true)

                assertThat(bandedNodes).isEqualTo(legacyNodes)
                val visitedTags = bandedNodes.mapNotNull { it.testTag }
                assertThat(visitedTags).doesNotContain("tile_3")
                assertThat(visitedTags)
                    .containsAtLeast(
                        "tile_0",
                        "center_donut",
                        "corner_l_cut",
                        "visible_child",
                        "offscreen_child",
                    )
            } finally {
                AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled = previousFlag
            }
        }
    }
}

private data class UncoveredSnapshot(
    val id: Int,
    val testTag: String?,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val isInMergingHiddenSubtree: Boolean,
)

@Composable
private fun PlacedRect(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Layout(
        content = {
            Layout(content, modifier) { measurables, _ ->
                val placeables = measurables.map { it.measure(Constraints()) }
                layout(width, height) { placeables.forEach { it.place(0, 0) } }
            }
        }
    ) { measurables, _ ->
        val placeables = measurables.map { it.measure(Constraints.fixed(width, height)) }
        layout(width, height) { placeables.forEach { it.place(x, y) } }
    }
}

@Composable
private fun AlignmentLineBox(
    line: AlignmentLine,
    linePos: Int,
    modifier: Modifier = Modifier,
    size: Int = 10,
) {
    Layout(modifier = modifier) { _, _ -> layout(size, size, mapOf(line to linePos)) {} }
}

private val ExtraKey =
    SemanticsPropertyKey<String>(
        "Extra",
        accessibilityExtraKey = "test.extra",
        mergePolicy = { parentValue, childValue -> parentValue ?: childValue },
    )

private class NewInstanceShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Rectangle(size.toRect())
}

/** Measures children with unbounded constraints and places them all at the origin. */
@Composable
private fun Root(content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}

/** A [size] x [size] pixel layout that places its children at the origin, in order. */
@Composable
private fun Box(
    modifier: Modifier = Modifier,
    size: Int = 10,
    content: @Composable () -> Unit = {},
) {
    Layout(content, modifier) { measurables, _ ->
        val placeables = measurables.map { it.measure(Constraints()) }
        layout(size, size) { placeables.forEach { it.place(0, 0) } }
    }
}

/** Measures its children but never places them. */
@Composable
private fun NotPlacingBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, _ ->
        measurables.forEach { it.measure(Constraints()) }
        layout(10, 10) {}
    }
}

/** Adds [padding] pixels on every side. */
private fun Modifier.pad(padding: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.offset(-2 * padding, -2 * padding))
    layout(placeable.width + 2 * padding, placeable.height + 2 * padding) {
        placeable.place(padding, padding)
    }
}
