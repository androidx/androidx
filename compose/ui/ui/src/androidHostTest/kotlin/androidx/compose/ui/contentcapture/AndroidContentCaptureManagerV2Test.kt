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

package androidx.compose.ui.contentcapture

import android.graphics.Rect
import android.os.Build
import android.os.Looper
import android.util.LongSparseArray
import android.view.View
import android.view.ViewGroup
import android.view.ViewStructure
import android.view.autofill.AutofillId
import android.view.translation.TranslationRequestValue
import android.view.translation.TranslationResponseValue
import android.view.translation.ViewTranslationRequest
import android.view.translation.ViewTranslationRequest.ID_TEXT
import android.view.translation.ViewTranslationResponse
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.enableUserInteraction
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.interactionBarrier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.clearTextSubstitution
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.isShowingTextSubstitution
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setTextSubstitution
import androidx.compose.ui.semantics.showTextSubstitution
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.textSubstitution
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Unit tests for Content Capture v2 reporting ([ContentCaptureV2Reporter] driven by
 * [AndroidContentCaptureManager]) against a fake v2 [ContentCaptureSessionWrapper].
 */
@OptIn(ExperimentalComposeUiApi::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.O) // AutofillId; for lint, Robolectric ignores it
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidContentCaptureManagerV2Test {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var androidComposeView: AndroidComposeView
    private lateinit var fakeSession: FakeContentCaptureSessionWrapper

    private var savedV2Flag: Boolean = false
    private var savedEnabledFlag: Boolean = true

    @Before
    fun setUp() {
        savedV2Flag = AndroidComposeUiFlags.isContentCaptureV2Enabled
        savedEnabledFlag = ContentCaptureManager.isEnabled
        AndroidComposeUiFlags.isContentCaptureV2Enabled = true
        ContentCaptureManager.isEnabled = true
    }

    @After
    fun tearDown() {
        AndroidComposeUiFlags.isContentCaptureV2Enabled = savedV2Flag
        ContentCaptureManager.isEnabled = savedEnabledFlag
    }

    data class PropertiesSnapshot(
        val parentId: AutofillId?,
        val hasParentId: Boolean,
        val bounds: Rect,
        val hasBounds: Boolean,
        val text: String?,
        val hasText: Boolean,
        val contentDescription: String?,
        val hasContentDescription: Boolean,
    )

    sealed class SessionEvent {
        data class AppearedOrChanged(val id: AutofillId, val props: PropertiesSnapshot) :
            SessionEvent()

        data class Disappeared(val id: AutofillId) : SessionEvent()
    }

    data class SimulatedNode(
        val id: AutofillId,
        val virtualId: Int,
        var parentId: AutofillId? = null,
        var bounds: Rect = Rect(),
        var text: String? = null,
        var contentDescription: String? = null,
        val children: MutableList<AutofillId> = mutableListOf(),
    )

    /**
     * Fake [ContentCaptureSessionWrapper] simulating the SDK 37.2 flat node map and child orphaning
     * semantics on `notifyNodeDisappeared`.
     *
     * The platform reports the host view itself, so the fake does not keep a node for it. A node
     * must appear under [hostAutofillId] or under a node that was reported before it. The fake
     * fails on any other parent: the reporter must report a parent before its children, and a node
     * without a parent is a separate root of the platform tree.
     */
    class FakeContentCaptureSessionWrapper(
        private val hostView: View,
        override val contentCaptureVersion: Int = ContentCaptureSessionWrapper.VERSION_2,
    ) : ContentCaptureSessionWrapper {
        /** [AutofillId] of the host view, the parent of the nodes directly under it. */
        val hostAutofillId: AutofillId
            get() = checkNotNull(ViewCompat.getAutofillId(hostView)).toAutofillId()

        val events = mutableListOf<SessionEvent>()
        private val autofillIdByVirtualId = LinkedHashMap<Int, AutofillId>()
        val virtualIdByAutofillId = LinkedHashMap<AutofillId, Int>()
        val activeNodes = LinkedHashMap<AutofillId, SimulatedNode>()

        /** Nodes reported directly under the host view. */
        val hostChildIds = LinkedHashSet<AutofillId>()

        /** Nodes without a parent: a node is only left here when its parent disappeared. */
        val rootNodeIds = LinkedHashSet<AutofillId>()

        /** Every node the platform promoted to a root because its parent disappeared first. */
        val orphanedChildIds = mutableListOf<AutofillId>()
        var v1CallCount: Int = 0

        override fun newAutofillId(virtualChildId: Long): AutofillId {
            val virtualIdInt = virtualChildId.toInt()
            val id = autofillIdByVirtualId.getOrPut(virtualIdInt) { newTestAutofillId() }
            virtualIdByAutofillId[id] = virtualIdInt
            return id
        }

        private fun newTestAutofillId(): AutofillId =
            checkNotNull(ViewCompat.getAutofillId(View(hostView.context))).toAutofillId()

        override fun newVirtualViewStructure(
            parentId: AutofillId,
            virtualId: Long,
        ): ViewStructure? {
            v1CallCount++
            return null
        }

        override fun notifyViewAppeared(node: ViewStructure) {
            v1CallCount++
        }

        override fun flush() {
            v1CallCount++
        }

        override fun notifyViewsAppeared(appearedNodes: List<ViewStructure>) {
            v1CallCount++
        }

        override fun notifyViewsDisappeared(virtualIds: LongArray) {
            v1CallCount++
        }

        override fun notifyViewDisappeared(id: AutofillId) {
            v1CallCount++
        }

        override fun notifyViewTextChanged(id: AutofillId, text: CharSequence?) {
            v1CallCount++
        }

        override fun notifyNodeAppearedOrChanged(
            id: AutofillId,
            parentId: AutofillId?,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            text: CharSequence?,
            contentDescription: CharSequence?,
            changed: Int,
        ) {
            val hasParentChange = (changed and ContentCaptureSessionWrapper.CHANGED_PARENT_ID) != 0
            val hasBoundsChange = (changed and ContentCaptureSessionWrapper.CHANGED_BOUNDS) != 0
            val hasTextChange = (changed and ContentCaptureSessionWrapper.CHANGED_TEXT) != 0
            val hasCdChange =
                (changed and ContentCaptureSessionWrapper.CHANGED_CONTENT_DESCRIPTION) != 0
            if (!hasParentChange && !hasBoundsChange && !hasTextChange && !hasCdChange) return
            val snapshot =
                PropertiesSnapshot(
                    parentId = if (hasParentChange) parentId else null,
                    hasParentId = hasParentChange,
                    bounds = if (hasBoundsChange) Rect(left, top, right, bottom) else Rect(),
                    hasBounds = hasBoundsChange,
                    // Keep null like the real wrapper, which clears a property with null.
                    text = if (hasTextChange) text?.toString() else null,
                    hasText = hasTextChange,
                    contentDescription = if (hasCdChange) contentDescription?.toString() else null,
                    hasContentDescription = hasCdChange,
                )
            applySnapshot(id, snapshot)
        }

        private fun applySnapshot(id: AutofillId, snapshot: PropertiesSnapshot) {
            events.add(SessionEvent.AppearedOrChanged(id, snapshot))

            val node =
                activeNodes.getOrPut(id) {
                    val created =
                        SimulatedNode(
                            id = id,
                            virtualId = virtualIdByAutofillId[id] ?: -1,
                        )
                    rootNodeIds.add(id)
                    created
                }

            if (snapshot.hasBounds) {
                node.bounds = Rect(snapshot.bounds)
            }
            if (snapshot.hasText) {
                node.text = snapshot.text
            }
            if (snapshot.hasContentDescription) {
                node.contentDescription = snapshot.contentDescription
            }
            if (snapshot.hasParentId) {
                val oldParent = node.parentId
                if (oldParent != null) {
                    activeNodes[oldParent]?.children?.remove(id)
                }
                hostChildIds.remove(id)
                val newParent = checkNotNull(snapshot.parentId)
                node.parentId = newParent
                rootNodeIds.remove(id)
                if (newParent == hostAutofillId) {
                    hostChildIds.add(id)
                } else {
                    val parentNode =
                        checkNotNull(activeNodes[newParent]) {
                            "Node $id appeared under $newParent, which is neither the host view " +
                                "nor a reported node"
                        }
                    if (id !in parentNode.children) {
                        parentNode.children.add(id)
                    }
                }
            }
        }

        override fun notifyNodeDisappeared(id: AutofillId) {
            events.add(SessionEvent.Disappeared(id))
            val removed = activeNodes.remove(id) ?: return
            rootNodeIds.remove(id)
            hostChildIds.remove(id)
            removed.parentId?.let { parentId -> activeNodes[parentId]?.children?.remove(id) }
            // Mirror platform SDK 37.2 behavior (#13): disappearing a parent orphans its children
            // and promotes them to root nodes unless they are also explicitly disappeared.
            for (childId in removed.children) {
                val child = activeNodes[childId] ?: continue
                child.parentId = null
                rootNodeIds.add(childId)
                orphanedChildIds.add(childId)
            }
            removed.children.clear()
        }

        fun clearEvents() {
            events.clear()
        }

        fun findNodeByText(text: String): SimulatedNode? =
            activeNodes.values.firstOrNull { it.text == text }

        fun findNodeByContentDescription(cd: String): SimulatedNode? =
            activeNodes.values.firstOrNull { it.contentDescription == cd }

        /**
         * Follows the parents of the node [id] and returns the id the chain ends at: the
         * [hostAutofillId] for a node under the host view, or `null` for a node under a separate
         * root.
         */
        fun rootOf(id: AutofillId): AutofillId? {
            var current = checkNotNull(activeNodes[id])
            while (true) {
                val parentId = current.parentId ?: return null
                if (parentId == hostAutofillId) return parentId
                current = checkNotNull(activeNodes[parentId])
            }
        }

        /**
         * Resolves the window rect of the node [id] the way the platform does: the bounds of every
         * node are relative to its parent, and a node under the host view is placed at the host's
         * location in the window. A node under a separate root is placed at the window origin.
         */
        fun windowRectOf(id: AutofillId): Rect {
            val rect = Rect(checkNotNull(activeNodes[id]).bounds)
            var parentId = activeNodes[id]?.parentId
            while (parentId != null) {
                if (parentId == hostAutofillId) {
                    val hostLocation = IntArray(2)
                    hostView.getLocationInWindow(hostLocation)
                    rect.offset(hostLocation[0], hostLocation[1])
                    break
                }
                val parent = checkNotNull(activeNodes[parentId])
                rect.offset(parent.bounds.left, parent.bounds.top)
                parentId = parent.parentId
            }
            return rect
        }
    }

    @Test
    fun managerV2_withFakeV2Session_reportsFullVisibleHierarchyAndRelativeBounds() {
        var showContainer by mutableStateOf(true)
        var showMidContentDescription by mutableStateOf(false)

        setContentWithFakeSession {

            // RootBox at (0, 0, 200, 200) places children at (10, 15)
            TestBox(childX = 10, childY = 15, width = 200, height = 200) {
                if (showContainer) {
                    // OuterBox at (10, 15) relative to RootBox, places MidBox at (20, 25)
                    TestBox(childX = 20, childY = 25, width = 150, height = 150) {
                        // MidBox at (20, 25) relative to OuterBox, places LeafText at (5, 7)
                        TestBox(
                            childX = 5,
                            childY = 7,
                            width = 100,
                            height = 100,
                            modifier =
                                if (showMidContentDescription) {
                                    Modifier.semantics { contentDescription = "MidContainer" }
                                } else {
                                    Modifier
                                },
                        ) {
                            // LeafText at (5, 7) relative to MidBox
                            TestTextNode(text = "LeafText", width = 40, height = 20)
                        }
                    }
                }
                // Non-text sibling container with Role + isTraversalGroup is also reported under
                // Content Capture v2 (matching android.view.View reporting all visible views).
                TestBox(
                    width = 30,
                    height = 30,
                    modifier =
                        Modifier.semantics {
                            role = Role.Button
                            isTraversalGroup = true
                        },
                ) {}
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        // 1. Initial state: all 5 placed, visible LayoutNodes (RootBox -> OuterBox -> MidBox ->
        // LeafText, plus the sibling Role.Button box) are reported in top-down order with
        // parent-relative bounds.
        val (rootBoxId, midId) =
            rule.runOnIdle {
                assertThat(fakeSession.activeNodes).hasSize(5)
                val leaf = fakeSession.findNodeByText("LeafText")!!
                assertThat(leaf.bounds).isEqualTo(Rect(5, 7, 45, 27))

                val mid = fakeSession.activeNodes[leaf.parentId]!!
                assertThat(mid.bounds).isEqualTo(Rect(20, 25, 120, 125))
                assertThat(mid.contentDescription).isNull()

                val outer = fakeSession.activeNodes[mid.parentId]!!
                assertThat(outer.bounds).isEqualTo(Rect(10, 15, 160, 165))

                val rootBox = fakeSession.activeNodes[outer.parentId]!!
                assertThat(rootBox.parentId).isEqualTo(fakeSession.hostAutofillId)
                assertThat(rootBox.bounds).isEqualTo(Rect(0, 0, 200, 200))
                assertThat(fakeSession.hostChildIds).containsExactly(rootBox.id)
                assertThat(fakeSession.rootNodeIds).isEmpty()
                rootBox.id to mid.id
            }

        // 2. Adding contentDescription to already-active MidBox emits a single content-only delta.
        fakeSession.clearEvents()
        rule.runOnIdle { showMidContentDescription = true }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.events).hasSize(1)
            val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(event.id).isEqualTo(midId)
            assertThat(event.props.hasContentDescription).isTrue()
            assertThat(event.props.contentDescription).isEqualTo("MidContainer")
            assertThat(event.props.hasParentId).isFalse()
            assertThat(event.props.hasBounds).isFalse()
        }

        // 3. Removing contentDescription from MidBox keeps MidBox reported and clears its
        // contentDescription by sending null.
        fakeSession.clearEvents()
        rule.runOnIdle { showMidContentDescription = false }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.activeNodes).hasSize(5)
            assertThat(fakeSession.events).hasSize(1)
            val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(event.id).isEqualTo(midId)
            assertThat(event.props.hasContentDescription).isTrue()
            assertThat(event.props.contentDescription).isNull()
        }

        // 4. Removing OuterBox detaches OuterBox, MidBox, and LeafText (children before parents),
        // while RootBox and the sibling Role.Button box remain reported.
        fakeSession.clearEvents()
        rule.runOnIdle { showContainer = false }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val disappeared = fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()
            assertThat(disappeared).hasSize(3)
            assertThat(fakeSession.orphanedChildIds).isEmpty()
            assertThat(fakeSession.activeNodes).hasSize(2)
            assertThat(fakeSession.hostChildIds).containsExactly(rootBoxId)
            assertThat(fakeSession.rootNodeIds).isEmpty()
        }
    }

    @Test
    fun hostNotAtWindowOrigin_reportsTopLevelNodesUnderHostWithHostRelativeBounds() {
        // Move the host view away from the window origin, like a Compose view inside a layout.
        rule.runOnUiThread {
            rule.activity.findViewById<View>(android.R.id.content).setPadding(30, 50, 0, 0)
        }

        setContentWithFakeSession {

            // TopBox at (0, 0, 200, 200) in the host places LeafText at (10, 15)
            TestBox(childX = 10, childY = 15, width = 200, height = 200) {
                TestTextNode(text = "LeafText", width = 40, height = 20)
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val hostLocationInWindow = IntArray(2)
            androidComposeView.getLocationInWindow(hostLocationInWindow)
            assertThat(hostLocationInWindow[0]).isAtLeast(30)
            assertThat(hostLocationInWindow[1]).isAtLeast(50)

            val hostAutofillId = androidComposeView.autofillId
            assertThat(fakeSession.hostAutofillId).isEqualTo(hostAutofillId)

            // The top-level node names the host view as its parent, so the platform attaches it
            // under the host instead of making it a second root. Its bounds are relative to the
            // host view, not to the window.
            assertThat(fakeSession.activeNodes).hasSize(2)
            val leaf = fakeSession.findNodeByText("LeafText")!!
            val topBox = fakeSession.activeNodes[leaf.parentId]!!
            assertThat(topBox.parentId).isEqualTo(hostAutofillId)
            assertThat(topBox.bounds).isEqualTo(Rect(0, 0, 200, 200))
            assertThat(leaf.bounds).isEqualTo(Rect(10, 15, 50, 35))
            assertThat(fakeSession.hostChildIds).containsExactly(topBox.id)
            assertThat(fakeSession.rootNodeIds).isEmpty()

            val appeared =
                fakeSession.events.filterIsInstance<SessionEvent.AppearedOrChanged>().filter {
                    it.props.hasParentId
                }
            assertThat(appeared.map { it.id }).containsExactly(topBox.id, leaf.id).inOrder()
            assertThat(appeared.map { it.props.parentId })
                .containsExactly(hostAutofillId, topBox.id)
                .inOrder()
        }
    }

    @Test
    fun nestedHostNotAtWindowOrigin_eachHostReportsTopLevelNodesUnderItself() {
        lateinit var innerHost: AndroidComposeView
        lateinit var innerSession: FakeContentCaptureSessionWrapper

        // Move the outer host away from the window origin, like a Compose view inside a layout.
        rule.runOnUiThread {
            rule.activity.findViewById<View>(android.R.id.content).setPadding(30, 50, 0, 0)
        }

        // A nested ComposeView in a padded container, like a ComposeView in a RecyclerView row.
        // The padding moves the nested host to (7, 11) in its container.
        val nestedHostContainer = rule.runOnUiThread {
            val nestedComposeView = ComposeView(rule.activity)
            nestedComposeView.setContent {
                innerHost = LocalView.current as AndroidComposeView
                innerSession = FakeContentCaptureSessionWrapper(hostView = innerHost)
                innerHost.contentCaptureManager.onContentCaptureSession = { innerSession }

                // InnerBox at (0, 0, 200, 200) in the nested host places InnerText at (10, 15)
                TestBox(childX = 10, childY = 15, width = 200, height = 200) {
                    TestTextNode(text = "InnerText", width = 40, height = 20)
                }
            }
            FrameLayout(rule.activity).apply {
                setPadding(7, 11, 0, 0)
                addView(nestedComposeView)
            }
        }

        setContentWithFakeSession {

            // OuterBox at (0, 0, 250, 250) in the outer host places OuterText and InteropBox at
            // (0, 0).
            TestBox(width = 250, height = 250) {
                TestTextNode(text = "OuterText", width = 40, height = 20)
                // InteropBox places the nested host's container at (20, 40) in the outer host, so
                // the nested host is at (27, 51) in the outer host.
                TestBox(childX = 20, childY = 40, width = 250, height = 250) {
                    AndroidView(factory = { nestedHostContainer })
                }
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val outerHostId = androidComposeView.autofillId
            val innerHostId = innerHost.autofillId
            assertThat(fakeSession.hostAutofillId).isEqualTo(outerHostId)
            assertThat(innerSession.hostAutofillId).isEqualTo(innerHostId)
            assertThat(innerHostId).isNotEqualTo(outerHostId)

            val outerLocation = IntArray(2)
            androidComposeView.getLocationInWindow(outerLocation)
            val innerLocation = IntArray(2)
            innerHost.getLocationInWindow(innerLocation)
            assertThat(outerLocation[0]).isAtLeast(30)
            assertThat(outerLocation[1]).isAtLeast(50)
            assertThat(innerLocation[0] - outerLocation[0]).isEqualTo(27)
            assertThat(innerLocation[1] - outerLocation[1]).isEqualTo(51)

            // Each host's top-level node names that host as its parent, not null and not the
            // other host, so the platform attaches it under the right view instead of making it a
            // separate root. Its bounds are relative to its own host, not to the window.
            assertThat(innerSession.activeNodes).hasSize(2)
            val innerText = innerSession.findNodeByText("InnerText")!!
            val innerBox = innerSession.activeNodes[innerText.parentId]!!
            assertThat(innerBox.parentId).isEqualTo(innerHostId)
            assertThat(innerBox.bounds).isEqualTo(Rect(0, 0, 200, 200))
            assertThat(innerSession.hostChildIds).containsExactly(innerBox.id)
            assertThat(innerSession.rootNodeIds).isEmpty()

            // OuterSession reports OuterBox, OuterText, InteropBox, and AndroidViewHolder.
            assertThat(fakeSession.activeNodes).hasSize(4)
            val outerText = fakeSession.findNodeByText("OuterText")!!
            val outerBox = fakeSession.activeNodes[outerText.parentId]!!
            assertThat(outerBox.parentId).isEqualTo(outerHostId)
            assertThat(outerBox.bounds).isEqualTo(Rect(0, 0, 250, 250))
            assertThat(fakeSession.hostChildIds).containsExactly(outerBox.id)
            assertThat(fakeSession.rootNodeIds).isEmpty()
            val holderView = nestedHostContainer.parent as View
            val holderNode = fakeSession.activeNodes[holderView.autofillId]!!
            assertThat(holderNode.bounds)
                .isEqualTo(Rect(20, 40, 20 + holderView.width, 40 + holderView.height))

            // A deeper node's bounds are relative to its Compose parent.
            assertThat(innerText.bounds).isEqualTo(Rect(10, 15, 50, 35))
            assertThat(outerText.bounds).isEqualTo(Rect(0, 0, 40, 20))

            // Every node's parent chain ends at its own host, and the hosts share no node ids.
            for (id in innerSession.activeNodes.keys) {
                assertThat(innerSession.rootOf(id)).isEqualTo(innerHostId)
            }
            for (id in fakeSession.activeNodes.keys) {
                assertThat(fakeSession.rootOf(id)).isEqualTo(outerHostId)
            }
            assertThat(innerSession.activeNodes.keys).containsNoneIn(fakeSession.activeNodes.keys)

            // The host location plus the bounds along the parent chain give the window rect.
            assertThat(innerSession.windowRectOf(innerText.id))
                .isEqualTo(
                    Rect(
                        innerLocation[0] + 10,
                        innerLocation[1] + 15,
                        innerLocation[0] + 50,
                        innerLocation[1] + 35,
                    )
                )
            assertThat(fakeSession.windowRectOf(outerText.id))
                .isEqualTo(
                    Rect(
                        outerLocation[0],
                        outerLocation[1],
                        outerLocation[0] + 40,
                        outerLocation[1] + 20,
                    )
                )
        }
    }

    @Test
    fun semanticsTraversalPerformance_o1DeltaUpdates_andZeroLegacySnapshotOrA11yCoupling() {
        val nodeCount = 100
        val texts = mutableStateListOf<String>().apply { repeat(nodeCount) { add("Item_$it") } }
        var unrelatedTag by mutableStateOf("tag_0")
        var movedItemOffset by mutableIntStateOf(0)

        setContentWithFakeSession {
            TestColumn(
                itemX = { index -> if (index == 77) movedItemOffset else 0 },
                itemY = { index -> index * 2 },
            ) {
                for (i in 0 until nodeCount) {
                    val modifier =
                        if (i == 42) {
                            Modifier.testTag(unrelatedTag)
                        } else {
                            Modifier
                        }
                    TestTextNode(
                        text = texts[i],
                        width = 50,
                        height = 2,
                        modifier = modifier,
                    )
                }
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        val item77InitialBounds = rule.runOnIdle {
            // 100 TestTextNodes + 1 TestColumn ancestor container
            assertThat(fakeSession.activeNodes).hasSize(nodeCount + 1)
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
            val initialBounds = Rect(fakeSession.findNodeByText("Item_77")!!.bounds)
            fakeSession.clearEvents()
            initialBounds
        }

        // 1. Single text update among 100 nodes -> O(1) listener delta, exactly 1 session call
        rule.runOnIdle { texts[42] = "Updated_Item_42" }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.events).hasSize(1)
            val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(event.props.hasText).isTrue()
            assertThat(event.props.text).isEqualTo("Updated_Item_42")
            assertThat(event.props.hasBounds).isFalse()
            assertThat(event.props.hasParentId).isFalse()
            fakeSession.clearEvents()
        }

        // 2. Unrelated semantics change (testTag) -> O(1) reference check skips flush, 0 calls
        rule.runOnIdle { unrelatedTag = "tag_1" }
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            assertThat(fakeSession.events).isEmpty()
        }

        // 3. Single node bounds change among 100 nodes -> exactly 1 bounds-only session call
        rule.runOnIdle { movedItemOffset = 15 }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.events).hasSize(1)
            val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(event.props.hasBounds).isTrue()
            assertThat(event.props.bounds)
                .isEqualTo(
                    Rect(
                        item77InitialBounds.left + 15,
                        item77InitialBounds.top,
                        item77InitialBounds.right + 15,
                        item77InitialBounds.bottom,
                    )
                )
            assertThat(event.props.hasText).isFalse()
            assertThat(event.props.hasParentId).isFalse()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun nodeReuseAndPasswordFiltering_handledCleanlyInV2() {
        var reuseKey by mutableIntStateOf(1)

        setContentWithFakeSession {
            TestColumn {
                ReusableContent(key = reuseKey) {
                    TestTextNode(
                        text = "Reused_$reuseKey",
                        width = 40,
                        height = 20,
                    )
                }
                TestBox(
                    width = 40,
                    height = 20,
                    modifier =
                        Modifier.semantics {
                            password()
                            text = AnnotatedString("TopSecret")
                            editableText = AnnotatedString("TopSecretEdit")
                        },
                ) {}
                TestBox(
                    width = 40,
                    height = 20,
                    modifier = Modifier.semantics(mergeDescendants = true) { password() },
                ) {
                    TestTextNode(text = "NestedSecret", width = 40, height = 20)
                }
                TestBox(
                    width = 40,
                    height = 20,
                    modifier =
                        Modifier.semantics {
                            role = Role.Button
                            isTraversalGroup = true
                        },
                ) {}
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        val (columnId, initialReusedNodeId) =
            rule.runOnIdle {
                assertThat(fakeSession.findNodeByText("TopSecret")).isNull()
                assertThat(fakeSession.findNodeByText("TopSecretEdit")).isNull()
                assertThat(fakeSession.findNodeByText("NestedSecret")).isNull()
                // All 6 visible nodes (TestColumn, Reused_1, two password boxes + NestedSecret with
                // text = null, and the Role.Button box) are reported in the hierarchy.
                assertThat(fakeSession.activeNodes).hasSize(6)
                val node = fakeSession.findNodeByText("Reused_1")!!
                node.parentId!! to node.id
            }

        fakeSession.clearEvents()
        rule.runOnIdle { reuseKey = 2 }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Reused_1")).isNull()
            val newNode = fakeSession.findNodeByText("Reused_2")
            assertThat(newNode).isNotNull()
            assertThat(newNode!!.id).isNotEqualTo(initialReusedNodeId)
            assertThat(newNode.parentId).isEqualTo(columnId)
            // TestColumn stayed active across child reuse without disappearing/reappearing.
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>())
                .containsExactly(SessionEvent.Disappeared(initialReusedNodeId))
        }
    }

    @Test
    fun movedContent_isReportedAgainUnderItsNewParent() {
        var inSecondBox by mutableStateOf(false)

        setContentWithFakeSession {
            val moved = remember {
                movableContentOf { TestTextNode(text = "Moved", width = 40, height = 20) }
            }
            TestColumn {
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "First", width = 40, height = 20)
                    if (!inSecondBox) moved()
                }
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "Second", width = 40, height = 20)
                    if (inSecondBox) moved()
                }
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        val movedId = rule.runOnIdle {
            val moved = fakeSession.findNodeByText("Moved")!!
            assertThat(moved.parentId).isEqualTo(fakeSession.findNodeByText("First")!!.parentId)
            fakeSession.clearEvents()
            moved.id
        }

        rule.runOnIdle { inSecondBox = true }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val moved = fakeSession.findNodeByText("Moved")!!
            val secondBoxId = fakeSession.findNodeByText("Second")!!.parentId
            assertThat(moved.parentId).isEqualTo(secondBoxId)
            // The move updates parentId and properties in place without disappearing the node.
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            val reparented = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(reparented.id).isEqualTo(movedId)
            assertThat(reparented.props.hasParentId).isTrue()
            assertThat(reparented.props.parentId).isEqualTo(secondBoxId)
            assertThat(fakeSession.orphanedChildIds).isEmpty()
            assertThat(fakeSession.rootNodeIds).isEmpty()
            assertThat(fakeSession.activeNodes).hasSize(6)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S) // ViewTranslationRequest
    fun uiTranslation_setAndShowTextSubstitution_doesNotReportTranslatedTextToSession() {
        var substitution by mutableStateOf<AnnotatedString?>(null)
        var showingSubstitution by mutableStateOf(false)

        setContentWithFakeSession {
            Layout(
                content = {},
                modifier =
                    Modifier.semantics {
                        text = AnnotatedString("Bonjour")
                        substitution?.let { textSubstitution = it }
                        if (substitution != null) {
                            isShowingTextSubstitution = showingSubstitution
                        }
                        setTextSubstitution {
                            substitution = it
                            true
                        }
                        showTextSubstitution {
                            showingSubstitution = it
                            true
                        }
                        clearTextSubstitution {
                            substitution = null
                            showingSubstitution = false
                            true
                        }
                    },
            ) { _, _ ->
                layout(60, 20) {}
            }
        }

        rule.runOnIdle { advancePastFlushInterval() }

        val virtualId = rule.runOnIdle {
            val node = fakeSession.findNodeByText("Bonjour")!!
            fakeSession.clearEvents()
            node.virtualId
        }

        // 1. Platform requests translation -> receives original untranslated text ("Bonjour").
        val collectedRequests = mutableListOf<ViewTranslationRequest?>()
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onCreateVirtualViewTranslationRequests(
                longArrayOf(virtualId.toLong()),
                IntArray(0),
            ) { request ->
                collectedRequests.add(request)
            }
        }

        rule.runOnIdle {
            assertThat(collectedRequests).hasSize(1)
            assertThat(collectedRequests.single())
                .isEqualTo(
                    ViewTranslationRequest.Builder(
                            androidComposeView.autofillId,
                            virtualId.toLong(),
                        )
                        .setValue(
                            ID_TEXT,
                            TranslationRequestValue.forText(AnnotatedString("Bonjour")),
                        )
                        .build()
                )
        }

        // 2. Platform delivers translated text ("Hello") and shows translation -> updates
        // TextSubstitution, NOT Text, so zero Content Capture updates are emitted (no recursion).
        rule.runOnIdle {
            val responses =
                LongSparseArray<ViewTranslationResponse?>().apply {
                    append(
                        virtualId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("Hello").build(),
                            )
                            .build(),
                    )
                }
            androidComposeView.contentCaptureManager.onVirtualViewTranslationResponses(
                androidComposeView.contentCaptureManager,
                responses,
            )
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.onShowTranslation() }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(substitution).isEqualTo(AnnotatedString("Hello"))
            assertThat(showingSubstitution).isTrue()
            assertThat(fakeSession.events).isEmpty()
            assertThat(fakeSession.findNodeByText("Bonjour")).isNotNull()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }

        // 3. Hide and clear translation -> toggles/clears substitution with zero CCAPI calls.
        rule.runOnIdle { androidComposeView.contentCaptureManager.onHideTranslation() }
        rule.runOnIdle {
            assertThat(showingSubstitution).isFalse()
            androidComposeView.contentCaptureManager.onClearTranslation()
        }
        rule.runOnIdle {
            assertThat(substitution).isNull()
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            assertThat(fakeSession.events).isEmpty()
        }
    }

    @Test
    fun detachThenStop_unregistersV2ReporterListeners() {
        setContentWithFakeSession {
            TestTextNode(text = "Node", width = 40, height = 20)
        }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isTrue()
            assertThat(androidComposeView.semanticsOwner.listeners.contains(manager.v2Reporter))
                .isTrue()

            // Detaching the view nulls contentCaptureSession and sets isV2Active = false; a
            // subsequent onStop must still unregister v2Reporter from semanticsOwner.listeners (I6)
            manager.onViewDetachedFromWindow(androidComposeView)
            assertThat(manager.isV2Active).isFalse()
            assertThat(manager.contentCaptureSession).isNull()

            manager.onStop(rule.activity)
            assertThat(androidComposeView.semanticsOwner.listeners.contains(manager.v2Reporter))
                .isFalse()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun temporaryDetach_removesVirtualNodesAndReReportsOnFinish() {
        setSingleNodeContent("Node")

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isTrue()
            fakeSession.clearEvents()

            // RecyclerView-style temporary detach: host nodes must disappear synchronously.
            androidComposeView.dispatchStartTemporaryDetach()
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isFalse()
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(1)
            assertThat(fakeSession.activeNodes).isEmpty()
            assertThat(manager.v2Reporter.activeNodes.isEmpty()).isTrue()

            fakeSession.clearEvents()
            androidComposeView.dispatchFinishTemporaryDetach()
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isTrue()
        }

        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun visibilityAggregated_hidesVirtualNodesAndReReportsWhenVisible() {
        setSingleNodeContent("Node")

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            fakeSession.clearEvents()

            androidComposeView.onVisibilityAggregated(false)
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isFalse()
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(1)
            assertThat(fakeSession.activeNodes).isEmpty()

            // Flushing while hidden must not report anything.
            fakeSession.clearEvents()
            advancePastFlushInterval()
            manager.v2Reporter.flush()
            assertThat(fakeSession.events).isEmpty()

            androidComposeView.onVisibilityAggregated(true)
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isTrue()
        }

        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun hidingHost_removesChildrenBeforeTheirParents() {
        setContentWithFakeSession {
            TestBox {
                TestColumn {
                    repeat(3) { index ->
                        TestBox(width = 50, height = 20) {
                            TestBox(width = 50, height = 20) {
                                TestTextNode(text = "Item $index", width = 40, height = 20)
                            }
                        }
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            // Root box, column, and three chains of two boxes and a text node.
            assertThat(fakeSession.activeNodes).hasSize(11)
            fakeSession.clearEvents()

            androidComposeView.onVisibilityAggregated(false)

            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(11)
            assertThat(fakeSession.activeNodes).isEmpty()
            // A parent removed before its children would make the platform promote them to roots.
            assertThat(fakeSession.orphanedChildIds).isEmpty()
        }
    }

    @Test
    fun invisibleAncestorAcrossStopAndStart_doesNotReportNodesUntilVisible() {
        setSingleNodeContent("Node")

        // The ComposeView hosting AndroidComposeView acts as the INVISIBLE ancestor.
        val ancestor = rule.runOnIdle { androidComposeView.parent as View }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            ancestor.visibility = View.INVISIBLE
        }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isFalse()
            assertThat(fakeSession.activeNodes).isEmpty()

            // Lifecycle stop/start while still INVISIBLE: the framework does not dispatch
            // onVisibilityAggregated(false) again, so onStart must read the actual view state.
            manager.onStop(rule.activity)
            manager.onStart(rule.activity)
            assertThat(manager.isV2Active).isTrue()
            assertThat(manager.v2Reporter.isHostVisibleAndAttached).isFalse()
            fakeSession.clearEvents()
            advancePastFlushInterval()
            manager.v2Reporter.flush()
            assertThat(fakeSession.events).isEmpty()
            assertThat(fakeSession.activeNodes).isEmpty()

            ancestor.visibility = View.VISIBLE
        }

        rule.runOnIdle {
            assertThat(androidComposeView.contentCaptureManager.v2Reporter.isHostVisibleAndAttached)
                .isTrue()
            advancePastFlushInterval()
        }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun realViewDetachAndReattach_unregistersAndRestoresV2Reporter() {
        setSingleNodeContent("Node")

        val composeView = rule.runOnIdle { androidComposeView.parent as View }
        val container = rule.runOnIdle { composeView.parent as ViewGroup }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            fakeSession.clearEvents()

            // Real detach: AndroidComposeView.onDetachedFromWindow removes the lifecycle observer
            // without onStop, so onViewDetachedFromWindow alone must tear down v2 reporting.
            container.removeView(composeView)
            assertThat(manager.isV2Active).isFalse()
            assertThat(manager.contentCaptureSession).isNull()
            assertThat(androidComposeView.semanticsOwner.listeners.contains(manager.v2Reporter))
                .isFalse()
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(1)
            assertThat(fakeSession.activeNodes).isEmpty()

            fakeSession.clearEvents()
            container.addView(composeView)
        }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isTrue()
            assertThat(androidComposeView.semanticsOwner.listeners.contains(manager.v2Reporter))
                .isTrue()
            advancePastFlushInterval()
        }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Node")).isNotNull()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun v2_changesAreFlushedBySchedule_andDebounced() {
        var text by mutableStateOf("Initial")

        setContentWithFakeSession {
            TestTextNode(text = text, width = 40, height = 20)
        }

        // 1. Initial appearance is flushed by the production schedule without manual flush calls.
        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Initial")).isNotNull()
            fakeSession.clearEvents()
        }

        // The schedule runs on the host view's handler and is spaced by uptime, not by the Compose
        // test clock. A long interval keeps the next flush pending until the test advances the
        // Robolectric clock past it.
        val intervalMillis = 10_000L
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.v2Reporter.flushIntervalMillis = intervalMillis
        }

        rule.mainClock.autoAdvance = false
        try {
            // 2. Two text changes inside the interval after the initial flush are coalesced into
            // one content event carrying the final value once the interval elapses.
            rule.runOnIdle { text = "First" }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertThat(fakeSession.events).isEmpty()
                text = "Second"
            }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle { assertThat(fakeSession.events).isEmpty() }

            rule.runOnIdle { advanceMainLooperBy(intervalMillis) }
            rule.runOnIdle {
                assertThat(fakeSession.events).hasSize(1)
                val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
                assertThat(event.props.hasText).isTrue()
                assertThat(event.props.text).isEqualTo("Second")
                fakeSession.clearEvents()
            }

            // 3. A change queued during the next interval sends nothing if the view detaches before
            // the scheduled flush runs.
            rule.runOnIdle { text = "AfterDetach" }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertThat(fakeSession.events).isEmpty()
                androidComposeView.contentCaptureManager.onViewDetachedFromWindow(
                    androidComposeView
                )
                fakeSession.clearEvents()
            }
            rule.runOnIdle { advanceMainLooperBy(intervalMillis) }
            rule.runOnIdle { assertThat(fakeSession.events).isEmpty() }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun reportedLeafLosesText_clearsTextAndKeepsNodeAndAncestorsReported() {
        var hasText by mutableStateOf(true)

        setContentWithFakeSession {
            TestBox(width = 100, height = 100) {
                TestBox(width = 80, height = 80) {
                    Layout(
                        content = {},
                        modifier =
                            if (hasText) {
                                Modifier.semantics { text = AnnotatedString("Leaf") }
                            } else {
                                Modifier
                            },
                    ) { _, _ ->
                        layout(40, 20) {}
                    }
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        val leafId = rule.runOnIdle {
            assertThat(fakeSession.activeNodes).hasSize(3)
            val leaf = fakeSession.findNodeByText("Leaf")!!
            fakeSession.clearEvents()
            leaf.id
        }

        rule.runOnIdle { hasText = false }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            // Matching platform View in CCAPI2, losing text clears text to null while keeping the
            // visible node and its ancestors in the hierarchy.
            assertThat(fakeSession.activeNodes).hasSize(3)
            assertThat(fakeSession.activeNodes[leafId]!!.text).isNull()
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            val cleared = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(cleared.id).isEqualTo(leafId)
            assertThat(cleared.props.hasText).isTrue()
            assertThat(cleared.props.text).isNull()
        }
    }

    @Test
    fun movedSubtree_reparentsInPlaceUnderNewParentWithoutDisappearing() {
        var inSecondBox by mutableStateOf(false)

        setContentWithFakeSession {
            val moved = remember {
                movableContentOf {
                    TestBox(width = 60, height = 30) {
                        TestBox(width = 50, height = 20) {
                            TestTextNode(text = "Moved", width = 40, height = 20)
                        }
                    }
                }
            }
            TestColumn {
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "First", width = 40, height = 20)
                    if (!inSecondBox) moved()
                }
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "Second", width = 40, height = 20)
                    if (inSecondBox) moved()
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val movedChainTopDown = rule.runOnIdle {
            val moved = fakeSession.findNodeByText("Moved")!!
            val innerBox = fakeSession.activeNodes[moved.parentId]!!
            val outerBox = fakeSession.activeNodes[innerBox.parentId]!!
            assertThat(outerBox.parentId).isEqualTo(fakeSession.findNodeByText("First")!!.parentId)
            fakeSession.clearEvents()
            listOf(outerBox.id, innerBox.id, moved.id)
        }

        rule.runOnIdle { inSecondBox = true }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            val updates = fakeSession.events.filterIsInstance<SessionEvent.AppearedOrChanged>()
            assertThat(updates.map { it.id }).containsExactlyElementsIn(movedChainTopDown).inOrder()
            assertThat(fakeSession.orphanedChildIds).isEmpty()

            val moved = fakeSession.findNodeByText("Moved")!!
            val innerBox = fakeSession.activeNodes[moved.parentId]!!
            val outerBox = fakeSession.activeNodes[innerBox.parentId]!!
            assertThat(outerBox.parentId).isEqualTo(fakeSession.findNodeByText("Second")!!.parentId)
            assertThat(fakeSession.rootNodeIds).isEmpty()
        }
    }

    @Test
    fun passwordToggled_clearsAndRestoresTextWhileKeepingNodesReported() {
        var isPassword by mutableStateOf(false)

        setContentWithFakeSession {
            TestBox(
                width = 100,
                height = 100,
                modifier =
                    if (isPassword) {
                        Modifier.semantics {
                            password()
                            contentDescription = "PasswordField"
                        }
                    } else {
                        Modifier.semantics { contentDescription = "PasswordField" }
                    },
            ) {
                TestTextNode(text = "SecretValue", width = 40, height = 20)
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        val textNodeId = rule.runOnIdle {
            assertThat(fakeSession.activeNodes).hasSize(2)
            val node = fakeSession.findNodeByText("SecretValue")!!
            fakeSession.clearEvents()
            node.id
        }

        rule.runOnIdle { isPassword = true }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            // Matching platform TextView, password nodes stay in the hierarchy with text = null.
            assertThat(fakeSession.activeNodes).hasSize(2)
            assertThat(fakeSession.findNodeByContentDescription("PasswordField")).isNotNull()
            assertThat(fakeSession.findNodeByText("SecretValue")).isNull()
            assertThat(fakeSession.activeNodes[textNodeId]!!.text).isNull()
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            fakeSession.clearEvents()
        }

        rule.runOnIdle { isPassword = false }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.activeNodes).hasSize(2)
            assertThat(fakeSession.findNodeByText("SecretValue")).isNotNull()
            assertThat(fakeSession.rootNodeIds).isEmpty()
        }
    }

    @Test
    fun sizeChange_whenParentReadsBaseline_reportsNewBounds() =
        assertBoundsReportedWhenParentReadsBaseline(changeText = false, moveWrapper = false)

    @Test
    fun sizeAndTextChange_whenParentReadsBaseline_reportsNewBoundsAndText() =
        assertBoundsReportedWhenParentReadsBaseline(changeText = true, moveWrapper = false)

    @Test
    fun sizeChange_whenParentReadsBaselineAndMovesWrapper_reportsNewBounds() =
        assertBoundsReportedWhenParentReadsBaseline(changeText = false, moveWrapper = true)

    @Test
    fun sizeAndTextChange_whenParentReadsBaselineAndMovesWrapper_reportsNewBoundsAndText() =
        assertBoundsReportedWhenParentReadsBaseline(changeText = true, moveWrapper = true)

    /**
     * A parent that reads a child's baseline while measuring, as the Material top app bar does with
     * its title, makes that child place its own children in alignment mode. Verifies that the
     * reporter observes updated bounds when the node resizes under that layout path.
     */
    private fun assertBoundsReportedWhenParentReadsBaseline(
        changeText: Boolean,
        moveWrapper: Boolean,
    ) {
        var text by mutableStateOf("Long title")
        var size by mutableStateOf(IntSize(200, 60))
        var wrapperOffset by mutableIntStateOf(5)

        setContentWithFakeSession {
            BaselineReadingParent(childOffset = { wrapperOffset }) {
                PaddedWrapper { BaselineTextNode(text) { size } }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        val nodeId = rule.runOnIdle {
            val node = fakeSession.findNodeByText("Long title")!!
            assertThat(node.bounds).isEqualTo(Rect(0, 0, 200, 60))
            fakeSession.clearEvents()
            node.id
        }

        // The size changes while the node stays at (0, 0) in its wrapper.
        rule.runOnIdle {
            size = IntSize(80, 30)
            if (changeText) text = "Short"
            if (moveWrapper) wrapperOffset = 40
        }
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            val updates =
                fakeSession.events.filterIsInstance<SessionEvent.AppearedOrChanged>().filter {
                    it.id == nodeId
                }
            assertThat(updates.filter { it.props.hasBounds }.map { it.props.bounds })
                .containsExactly(Rect(0, 0, 80, 30))
            assertThat(updates.filter { it.props.hasText }.map { it.props.text })
                .isEqualTo(if (changeText) listOf("Short") else emptyList<String>())
            assertThat(
                    fakeSession.findNodeByText(if (changeText) "Short" else "Long title")!!.bounds
                )
                .isEqualTo(Rect(0, 0, 80, 30))
        }
    }

    @Test
    fun nodeAppearing_whenParentReadsBaseline_isReportedWithItsBounds() {
        var show by mutableStateOf(false)

        setContentWithFakeSession {
            BaselineReadingParent(childOffset = { 5 }) {
                PaddedWrapper {
                    // A first child keeps the wrapper reported and placed before the text appears.
                    TestTextNode(text = "Always", width = 20, height = 10)
                    if (show) BaselineTextNode("Appears") { IntSize(80, 30) }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()
        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Appears")).isNull()
            fakeSession.clearEvents()
        }

        // The new node is placed for the first time while its wrapper is placing for alignment.
        rule.runOnIdle { show = true }
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            val node = fakeSession.findNodeByText("Appears")
            assertThat(node).isNotNull()
            assertThat(node!!.bounds).isEqualTo(Rect(0, 0, 80, 30))
            assertThat(node.parentId).isEqualTo(fakeSession.findNodeByText("Always")!!.parentId)
        }
    }

    @Test
    fun version2Session_usesV2Path_andDoesNotInitializeV1State() {
        var text by mutableStateOf("V2Node")

        setContentWithFakeSession {
            TestTextNode(text = text, width = 40, height = 20)
        }
        rule.runOnIdle { advancePastFlushInterval() }

        // A semantics and layout change would post the v1 change checker if v1 were reporting.
        rule.runOnIdle { text = "V2NodeChanged" }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isTrue()
            assertThat(manager.isV2ReporterInitialized).isTrue()
            assertThat(manager.isV1StateInitialized).isFalse()
            assertThat(fakeSession.findNodeByText("V2NodeChanged")).isNotNull()
            assertThat(fakeSession.v1CallCount).isEqualTo(0)
        }
    }

    @Test
    fun pathChangeBetweenStarts_keepsOnlyTheActivePathInitialized() {
        setSingleNodeContent("Node")

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isTrue()
            assertThat(manager.isV2ReporterInitialized).isTrue()
            assertThat(manager.isV1StateInitialized).isFalse()
            val reporter = manager.v2Reporter

            // The next start picks v1: the reporter is dropped and v1 creates its own state.
            manager.onStop(rule.activity)
            AndroidComposeUiFlags.isContentCaptureV2Enabled = false
            manager.onStart(rule.activity)
            assertThat(manager.isV2Active).isFalse()
            assertThat(manager.isV2ReporterInitialized).isFalse()
            assertThat(manager.isV1StateInitialized).isTrue()
            assertThat(androidComposeView.semanticsOwner.listeners.contains(reporter)).isFalse()

            // The start after that picks v2 again: the v1 state is dropped.
            manager.onStop(rule.activity)
            AndroidComposeUiFlags.isContentCaptureV2Enabled = true
            manager.onStart(rule.activity)
            assertThat(manager.isV2Active).isTrue()
            assertThat(manager.isV2ReporterInitialized).isTrue()
            assertThat(manager.isV1StateInitialized).isFalse()
        }
    }

    @Test
    fun flagOff_usesV1Path_andDoesNotInitializeV2Reporter() {
        AndroidComposeUiFlags.isContentCaptureV2Enabled = false

        setContentWithFakeSession {
            TestTextNode(text = "V1Node", width = 40, height = 20)
        }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isFalse()
            assertThat(manager.isV2ReporterInitialized).isFalse()
            assertThat(fakeSession.events).isEmpty()
            assertThat(fakeSession.activeNodes).isEmpty()
            assertThat(fakeSession.v1CallCount).isGreaterThan(0)
        }
    }

    @Test
    fun version1Session_withFlagOn_usesV1Path_andDoesNotInitializeV2Reporter() {
        setContentWithFakeSession(ContentCaptureSessionWrapper.VERSION_1) {
            TestTextNode(text = "V1SessionNode", width = 40, height = 20)
        }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isFalse()
            assertThat(manager.isV2ReporterInitialized).isFalse()
            assertThat(fakeSession.events).isEmpty()
            assertThat(fakeSession.activeNodes).isEmpty()
            assertThat(fakeSession.v1CallCount).isGreaterThan(0)
        }
    }

    @Test
    fun invisibleNodes_alphaZeroOrUnplaced_areNotReported_untilVisible() {
        var isOpaque by mutableStateOf(false)
        var isPlaced by mutableStateOf(false)

        setContentWithFakeSession {
            TestColumn {
                TestBox(modifier = Modifier.alpha(if (isOpaque) 1f else 0f)) {
                    TestTextNode(text = "AlphaNode", width = 40, height = 20)
                }
                Layout(content = { TestTextNode(text = "PlacedNode", width = 40, height = 20) }) {
                    measurables,
                    constraints ->
                    val placeable = measurables.single().measure(constraints)
                    layout(40, 20) {
                        if (isPlaced) {
                            placeable.place(0, 0)
                        }
                    }
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            // TestColumn and the outer custom Layout are placed and opaque; AlphaBox, AlphaNode,
            // and unplaced PlacedNode are omitted.
            assertThat(fakeSession.findNodeByText("AlphaNode")).isNull()
            assertThat(fakeSession.findNodeByText("PlacedNode")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
        }

        rule.runOnIdle {
            isOpaque = true
            isPlaced = true
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("AlphaNode")).isNotNull()
            assertThat(fakeSession.findNodeByText("PlacedNode")).isNotNull()
            assertThat(fakeSession.activeNodes).hasSize(5)
            fakeSession.clearEvents()
        }

        rule.runOnIdle {
            isOpaque = false
            isPlaced = false
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("AlphaNode")).isNull()
            assertThat(fakeSession.findNodeByText("PlacedNode")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
            assertThat(fakeSession.orphanedChildIds).isEmpty()
        }
    }

    @Test
    fun leafAlphaZero_andDynamicLayerAlphaCrossing_hidesAndRevealsNode() {
        var leafAlpha by mutableStateOf(0f)

        setContentWithFakeSession {
            TestColumn {
                // Modifier.alpha / graphicsLayer places its layer on outerCoordinator.wrapped;
                // chaining it before the leaf's semantics modifier must still hide the leaf and
                // schedule flushes when layer alpha crosses <= 0f without layout/semantics changes.
                TestTextNode(
                    text = "FadingLeaf",
                    width = 40,
                    height = 20,
                    modifier = Modifier.graphicsLayer { alpha = leafAlpha },
                )
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("FadingLeaf")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1) // Only TestColumn
        }

        // Crossing 0f -> 0.5f triggers onLayerTransparencyChanged -> layoutChangedSinceFlush =
        // true.
        rule.runOnIdle { leafAlpha = 0.5f }
        rule.runOnIdle {
            assertThat(androidComposeView.contentCaptureManager.v2Reporter.layoutChangedSinceFlush)
                .isTrue()
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            assertThat(fakeSession.findNodeByText("FadingLeaf")).isNotNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
            fakeSession.clearEvents()
        }

        // Intermediate opaque-to-opaque 0.5f -> 0.8f does not trigger a tree walk.
        rule.runOnIdle { leafAlpha = 0.8f }
        rule.runOnIdle {
            assertThat(androidComposeView.contentCaptureManager.v2Reporter.layoutChangedSinceFlush)
                .isFalse()
        }

        // Crossing 0.8f -> 0f triggers onLayerTransparencyChanged -> removes FadingLeaf on flush.
        rule.runOnIdle { leafAlpha = 0f }
        rule.runOnIdle {
            assertThat(androidComposeView.contentCaptureManager.v2Reporter.layoutChangedSinceFlush)
                .isTrue()
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            assertThat(fakeSession.findNodeByText("FadingLeaf")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q) // Handler.hasCallbacks
    fun layerAlphaCrossing_underV1_doesNotPostChangeChecker() {
        var leafAlpha by mutableStateOf(1f)

        setContentWithFakeSession(contentCaptureVersion = ContentCaptureSessionWrapper.VERSION_1) {
            TestColumn {
                TestTextNode(
                    text = "FadingLeaf",
                    width = 40,
                    height = 20,
                    modifier = Modifier.graphicsLayer { alpha = leafAlpha },
                )
            }
        }
        // Runs the v1 checks left from the first layout. The long interval then keeps any check
        // that a later change posts pending, so the test can see it.
        rule.runOnIdle { advanceMainLooperBy(1_000L) }
        val callsBefore = rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isFalse()
            assertThat(checkNotNull(manager.handler).hasCallbacks(manager)).isFalse()
            manager.SendRecurringContentCaptureEventsIntervalMillis = 3_600_000L
            fakeSession.v1CallCount
        }

        // Only the layer alpha changes, and it crosses zero. Hiding fully transparent nodes is
        // Content Capture v2 behaviour, so the v1 change checker is not posted for it.
        rule.runOnIdle { leafAlpha = 0f }
        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(checkNotNull(manager.handler).hasCallbacks(manager)).isFalse()
            assertThat(manager.isV2ReporterInitialized).isFalse()
            assertThat(fakeSession.v1CallCount).isEqualTo(callsBefore)
        }
    }

    @Test
    fun transparentLayerBelowSemantics_hidesOnlyChildren() {
        var alpha by mutableStateOf(1f)

        setContentWithFakeSession {
            TestBox(
                modifier =
                    Modifier.semantics { text = AnnotatedString("Parent") }
                        .graphicsLayer {}
                        .alpha(alpha)
            ) {
                TestTextNode(text = "Child", width = 40, height = 20)
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Parent")).isNotNull()
            assertThat(fakeSession.findNodeByText("Child")).isNotNull()
        }

        rule.runOnIdle { alpha = 0f }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Parent")).isNotNull()
            assertThat(fakeSession.findNodeByText("Child")).isNull()
            assertThat(fakeSession.orphanedChildIds).isEmpty()
        }
    }

    @Test
    fun intraNodeLayoutAndLayerModifiers_reportSemanticsCoordinatorBoundsAndUpdates() {
        var offsetX by mutableIntStateOf(25)
        var layerTx by mutableStateOf(10f)

        setContentWithFakeSession {
            // Plain padded container (no semantics): boundsCoordinator = innerCoordinator at (12,
            // 16)
            TestBox(
                width = 200,
                height = 200,
                modifier =
                    Modifier.layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        layout(p.width + 24, p.height + 32) { p.place(12, 16) }
                    },
            ) {
                // Leaf text with intra-node layout offset + graphicsLayer translation before
                // TestTextNode's semantics modifier.
                TestTextNode(
                    text = "OffsetLeaf",
                    width = 40,
                    height = 20,
                    modifier =
                        Modifier.layout { measurable, constraints ->
                                val p = measurable.measure(constraints)
                                layout(100, 80) { p.place(offsetX, 30) }
                            }
                            .graphicsLayer { translationX = layerTx },
                )
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        val leafId = rule.runOnIdle {
            val leaf = fakeSession.findNodeByText("OffsetLeaf")!!
            val parentBox = fakeSession.activeNodes[leaf.parentId]!!
            // Plain padded TestBox reports innerCoordinator at (12, 16, 212, 216) in host, and
            // OffsetLeaf reports (offsetX + layerTx, 30) = (35, 30, 75, 50) relative to it —
            // reconstructing (47, 46, 87, 66) in host without double-counting padding!
            assertThat(parentBox.bounds).isEqualTo(Rect(12, 16, 212, 216))
            assertThat(leaf.bounds).isEqualTo(Rect(35, 30, 75, 50))
            fakeSession.clearEvents()
            leaf.id
        }

        // Animating intra-node layout offset + layer translation on a leaf schedules a bounds
        // update.
        rule.runOnIdle {
            offsetX = 40
            layerTx = 15f
        }
        rule.runOnIdle {
            assertThat(androidComposeView.contentCaptureManager.v2Reporter.layoutChangedSinceFlush)
                .isTrue()
            androidComposeView.contentCaptureManager.v2Reporter.flush()
            assertThat(fakeSession.events).hasSize(1)
            val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(event.id).isEqualTo(leafId)
            assertThat(event.props.bounds).isEqualTo(Rect(55, 30, 95, 50))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun clearAndSetSemantics_hidesStrictDescendants_andSkipsThemInTranslation() {
        var clearDescendants by mutableStateOf(true)
        var childSubstitution by mutableStateOf<AnnotatedString?>(null)

        setContentWithFakeSession {
            TestBox(
                width = 120,
                height = 60,
                modifier =
                    if (clearDescendants) {
                        Modifier.clearAndSetSemantics { contentDescription = "SummaryCard" }
                    } else {
                        Modifier.semantics { contentDescription = "SummaryCard" }
                    },
            ) {
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            text = AnnotatedString("ClearedChild")
                            setTextSubstitution {
                                childSubstitution = it
                                true
                            }
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val childSemanticsId = rule.runOnIdle {
            assertThat(fakeSession.findNodeByContentDescription("SummaryCard")).isNotNull()
            assertThat(fakeSession.findNodeByText("ClearedChild")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1)
            // Find the cleared child's semanticsId in layoutNodes to verify translation skips it.
            val rootBoxNode = androidComposeView.root.children.single()
            rootBoxNode.children.single().semanticsId
        }

        rule.runOnIdle {
            val collected = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.contentCaptureManager.onCreateVirtualViewTranslationRequests(
                longArrayOf(childSemanticsId.toLong()),
                intArrayOf(),
            ) {
                collected.add(it)
            }
            assertThat(collected).isEmpty()

            val responses = LongSparseArray<ViewTranslationResponse?>()
            responses.put(
                childSemanticsId.toLong(),
                ViewTranslationResponse.Builder(androidComposeView.autofillId)
                    .setValue(
                        ID_TEXT,
                        TranslationResponseValue.Builder(0).setText("Translated").build(),
                    )
                    .build(),
            )
            androidComposeView.contentCaptureManager.onVirtualViewTranslationResponses(
                androidComposeView.contentCaptureManager,
                responses,
            )
        }
        rule.runOnIdle { assertThat(childSubstitution).isNull() }

        // Turning clearAndSetSemantics off reveals the child node.
        fakeSession.clearEvents()
        rule.runOnIdle { clearDescendants = false }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("ClearedChild")).isNotNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
            fakeSession.clearEvents()
        }

        // Turning clearAndSetSemantics back on while SummaryCard keeps contentDescription prunes
        // the child node while keeping SummaryCard reported.
        rule.runOnIdle { clearDescendants = true }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByContentDescription("SummaryCard")).isNotNull()
            assertThat(fakeSession.findNodeByText("ClearedChild")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1)
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(1)
        }
    }

    @Test
    fun androidViewInterop_reportsHolderAutofillIdUnderComposeParentWithInnerBounds() {
        lateinit var hostedTextView: TextView

        setContentWithFakeSession {
            TestBox(childX = 10, childY = 20, width = 200, height = 200) {
                AndroidView(
                    factory = { ctx ->
                        TextView(ctx)
                            .apply {
                                text = "PlatformView"
                                layoutParams = ViewGroup.LayoutParams(60, 30)
                            }
                            .also { hostedTextView = it }
                    },
                    modifier =
                        Modifier.layout { measurable, constraints ->
                                val p = measurable.measure(constraints)
                                layout(p.width + 14, p.height + 18) { p.place(7, 9) }
                            }
                            .semantics { contentDescription = "HostedLabel" },
                )
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val holder = hostedTextView.parent as View
            val holderNode = fakeSession.activeNodes[holder.autofillId]
            assertThat(holderNode).isNotNull()
            val outerBox = fakeSession.activeNodes[holderNode!!.parentId]!!
            assertThat(outerBox.parentId).isEqualTo(androidComposeView.autofillId)
            // TestBox places child at (10, 20), and AndroidView's padding modifier offsets the
            // inner coordinator by (7, 9), so AndroidViewHolder is at (17, 29, 77, 59) relative to
            // TestBox (matching holder.left/top in AndroidComposeView).
            assertThat(holderNode.bounds).isEqualTo(Rect(17, 29, 77, 59))
            assertThat(holderNode.contentDescription).isEqualTo("HostedLabel")
        }
    }

    @Test
    fun deactivatedNode_disappears_andReappearsOnReactivation() {
        var active by mutableStateOf(true)

        setContentWithFakeSession {
            TestBox(width = 100, height = 100) {
                ReusableContentHost(active = active) {
                    TestTextNode(text = "Deactivatable", width = 40, height = 20)
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Deactivatable")).isNotNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
            fakeSession.clearEvents()
        }

        rule.runOnIdle { active = false }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            // Deactivatable disappears while the outer visible TestBox stays reported.
            assertThat(fakeSession.findNodeByText("Deactivatable")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1)
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(1)
            fakeSession.clearEvents()
        }

        rule.runOnIdle { active = true }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Deactivatable")).isNotNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
            assertThat(fakeSession.rootNodeIds).isEmpty()
        }
    }

    @Test
    fun stopThenStartWithNewSession_reportsTreeToNewSessionOnly() {
        setContentWithFakeSession {
            TestBox(width = 100, height = 100) {
                TestTextNode(text = "SessionNode", width = 40, height = 20)
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        val firstSession = fakeSession
        lateinit var secondSession: FakeContentCaptureSessionWrapper

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(firstSession.activeNodes).hasSize(2)
            firstSession.clearEvents()

            manager.onStop(rule.activity)
            assertThat(firstSession.events.filterIsInstance<SessionEvent.Disappeared>()).hasSize(2)
            assertThat(firstSession.activeNodes).isEmpty()
            assertThat(firstSession.orphanedChildIds).isEmpty()

            firstSession.clearEvents()
            secondSession = FakeContentCaptureSessionWrapper(hostView = androidComposeView)
            manager.onContentCaptureSession = { secondSession }
            manager.onStart(rule.activity)
            manager.v2Reporter.flush()
        }

        rule.runOnIdle {
            assertThat(firstSession.events).isEmpty()
            assertThat(firstSession.activeNodes).isEmpty()
            assertThat(secondSession.activeNodes).hasSize(2)
            assertThat(secondSession.findNodeByText("SessionNode")).isNotNull()
            assertThat(secondSession.rootNodeIds).isEmpty()
        }
    }

    @Test
    fun textSources_editableTextWinsOverText_andContentDescriptionOnlyNodeIsReported() {
        setContentWithFakeSession {
            TestColumn {
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            editableText = AnnotatedString("EditableWinner")
                            inputText = AnnotatedString("InputFallback")
                            text = AnnotatedString("StaticFallback")
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            inputText = AnnotatedString("InputWinner")
                            text = AnnotatedString("StaticIgnored")
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
                Layout(
                    content = {},
                    modifier = Modifier.semantics { contentDescription = "OnlyCd" },
                ) { _, _ ->
                    layout(40, 20) {}
                }
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            text = AnnotatedString("BothText")
                            contentDescription = "BothCd"
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("EditableWinner")).isNotNull()
            assertThat(fakeSession.findNodeByText("InputFallback")).isNull()
            assertThat(fakeSession.findNodeByText("StaticFallback")).isNull()
            assertThat(fakeSession.findNodeByText("InputWinner")).isNotNull()
            assertThat(fakeSession.findNodeByText("StaticIgnored")).isNull()

            val cdOnly = fakeSession.findNodeByContentDescription("OnlyCd")
            assertThat(cdOnly).isNotNull()
            assertThat(cdOnly!!.text).isNull()

            val both = fakeSession.findNodeByText("BothText")
            assertThat(both).isNotNull()
            assertThat(both!!.contentDescription).isEqualTo("BothCd")
        }
    }

    @Test
    fun ancestorMoves_onlyAncestorGetsBoundsDelta() {
        var ancestorX by mutableIntStateOf(10)

        setContentWithFakeSession {
            TestBox(childX = ancestorX, childY = 15, width = 200, height = 200) {
                TestBox(childX = 5, childY = 7, width = 80, height = 60) {
                    TestTextNode(text = "Child", width = 40, height = 20)
                }
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        val (movingBoxId, childId) =
            rule.runOnIdle {
                val child = fakeSession.findNodeByText("Child")!!
                assertThat(child.bounds).isEqualTo(Rect(5, 7, 45, 27))
                val movingBox = fakeSession.activeNodes[child.parentId]!!
                assertThat(movingBox.bounds).isEqualTo(Rect(10, 15, 90, 75))
                fakeSession.clearEvents()
                movingBox.id to child.id
            }

        rule.runOnIdle { ancestorX = 30 }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            // Only the moving ancestor's parent-relative bounds changed; the child's bounds
            // relative to that ancestor stayed (5, 7, 45, 27).
            assertThat(fakeSession.events).hasSize(1)
            val event = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(event.id).isEqualTo(movingBoxId)
            assertThat(event.props.hasBounds).isTrue()
            assertThat(event.props.bounds).isEqualTo(Rect(30, 15, 110, 75))
            assertThat(fakeSession.activeNodes[childId]!!.bounds).isEqualTo(Rect(5, 7, 45, 27))
        }
    }

    @Test
    fun linkTestMarkerAndEmptyText_rules() {
        setContentWithFakeSession {
            TestColumn {
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            this[SemanticsProperties.LinkTestMarker] = Unit
                            text = AnnotatedString("LinkMarkerText")
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
                TestTextNode(text = "", width = 40, height = 20)
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("LinkMarkerText")).isNull()
            assertThat(fakeSession.findNodeByText("")).isNotNull()
            // Only TestColumn and the empty-string text node are reported.
            assertThat(fakeSession.activeNodes).hasSize(2)
        }
    }

    @Test
    fun version1To2SessionSwitchAcrossRestart() {
        setContentWithFakeSession {
            TestTextNode(text = "SwitchNode", width = 40, height = 20)
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            val manager = androidComposeView.contentCaptureManager
            assertThat(manager.isV2Active).isTrue()
            assertThat(androidComposeView.semanticsOwner.listeners.contains(manager.v2Reporter))
                .isTrue()

            manager.onStop(rule.activity)
            val v1Session =
                FakeContentCaptureSessionWrapper(
                    hostView = androidComposeView,
                    contentCaptureVersion = ContentCaptureSessionWrapper.VERSION_1,
                )
            manager.onContentCaptureSession = { v1Session }
            manager.onStart(rule.activity)

            assertThat(manager.isV2Active).isFalse()
            assertThat(androidComposeView.semanticsOwner.listeners.contains(manager.v2Reporter))
                .isFalse()
            assertThat(v1Session.events).isEmpty()
            assertThat(v1Session.v1CallCount).isGreaterThan(0)
        }
    }

    @Test
    fun emptyEditableTextField_isReportedOnAppear_andClearingSendsEmptyStringWithoutDisappearing() {
        var fieldText by mutableStateOf("")

        setContentWithFakeSession {
            Layout(
                content = {},
                modifier =
                    Modifier.semantics {
                        inputText = AnnotatedString(fieldText)
                        editableText = AnnotatedString(fieldText)
                    },
            ) { _, _ ->
                layout(80, 24) {}
            }
        }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        val fieldId = rule.runOnIdle {
            val node = fakeSession.findNodeByText("")
            assertThat(node).isNotNull()
            fakeSession.clearEvents()
            node!!.id
        }

        // Typing updates the reported text from "" to "Hello".
        rule.runOnIdle { fieldText = "Hello" }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.events).hasSize(1)
            val typed = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(typed.id).isEqualTo(fieldId)
            assertThat(typed.props.hasText).isTrue()
            assertThat(typed.props.text).isEqualTo("Hello")
            fakeSession.clearEvents()
        }

        // Clearing sets editableText back to "" (not null), which sends a content delta with ""
        // and keeps the node in activeNodes instead of disappearing it.
        rule.runOnIdle { fieldText = "" }
        rule.runOnIdle { androidComposeView.contentCaptureManager.v2Reporter.flush() }

        rule.runOnIdle {
            assertThat(fakeSession.events).hasSize(1)
            val cleared = fakeSession.events.single() as SessionEvent.AppearedOrChanged
            assertThat(cleared.id).isEqualTo(fieldId)
            assertThat(cleared.props.hasText).isTrue()
            assertThat(cleared.props.text).isEqualTo("")
            assertThat(fakeSession.activeNodes).containsKey(fieldId)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun passwordSubtree_isSkippedByUiTranslation_andRestoredWhenUnmasked() {
        var isPassword by mutableStateOf(true)
        var directSubstitution by mutableStateOf<AnnotatedString?>(AnnotatedString("OldDirect"))
        var directShowing by mutableStateOf(false)
        var directShowCalls = 0
        var directClearCalls = 0
        var childSubstitution by mutableStateOf<AnnotatedString?>(AnnotatedString("OldChild"))
        var childShowing by mutableStateOf(false)
        var childShowCalls = 0
        var childClearCalls = 0

        setContentWithFakeSession {
            TestColumn {
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            if (isPassword) password()
                            text = AnnotatedString("DirectSecret")
                            directSubstitution?.let { textSubstitution = it }
                            if (directSubstitution != null) {
                                isShowingTextSubstitution = directShowing
                            }
                            setTextSubstitution {
                                directSubstitution = it
                                true
                            }
                            showTextSubstitution {
                                directShowCalls++
                                directShowing = it
                                true
                            }
                            clearTextSubstitution {
                                directClearCalls++
                                directSubstitution = null
                                directShowing = false
                                true
                            }
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
                TestBox(
                    width = 60,
                    height = 20,
                    modifier = Modifier.semantics { if (isPassword) password() },
                ) {
                    Layout(
                        content = {},
                        modifier =
                            Modifier.semantics {
                                text = AnnotatedString("ChildSecret")
                                childSubstitution?.let { textSubstitution = it }
                                if (childSubstitution != null) {
                                    isShowingTextSubstitution = childShowing
                                }
                                setTextSubstitution {
                                    childSubstitution = it
                                    true
                                }
                                showTextSubstitution {
                                    childShowCalls++
                                    childShowing = it
                                    true
                                }
                                clearTextSubstitution {
                                    childClearCalls++
                                    childSubstitution = null
                                    childShowing = false
                                    true
                                }
                            },
                    ) { _, _ ->
                        layout(40, 20) {}
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (directVirtualId, childVirtualId) =
            rule.runOnIdle {
                val columnNode = androidComposeView.root.children.single()
                val directNode = columnNode.children[0]
                val passwordBoxNode = columnNode.children[1]
                val childNode = passwordBoxNode.children.single()

                // Both nodes stay in activeNodes with text = null.
                val directReported =
                    fakeSession.activeNodes.values.single { it.virtualId == directNode.semanticsId }
                val childReported =
                    fakeSession.activeNodes.values.single { it.virtualId == childNode.semanticsId }
                assertThat(directReported.text).isNull()
                assertThat(childReported.text).isNull()
                directNode.semanticsId to childNode.semanticsId
            }

        // Translation requests, responses, and show/hide/clear all skip password subtrees.
        rule.runOnIdle {
            val collected = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.contentCaptureManager.onCreateVirtualViewTranslationRequests(
                longArrayOf(directVirtualId.toLong(), childVirtualId.toLong()),
                intArrayOf(),
            ) {
                collected.add(it)
            }
            assertThat(collected).isEmpty()

            val responses =
                LongSparseArray<ViewTranslationResponse?>().apply {
                    put(
                        directVirtualId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("LeakedDirect").build(),
                            )
                            .build(),
                    )
                    put(
                        childVirtualId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("LeakedChild").build(),
                            )
                            .build(),
                    )
                }
            androidComposeView.contentCaptureManager.onVirtualViewTranslationResponses(
                androidComposeView.contentCaptureManager,
                responses,
            )
            androidComposeView.contentCaptureManager.onShowTranslation()
            androidComposeView.contentCaptureManager.onHideTranslation()
            androidComposeView.contentCaptureManager.onClearTranslation()
        }
        rule.runOnIdle {
            assertThat(directSubstitution).isEqualTo(AnnotatedString("OldDirect"))
            assertThat(childSubstitution).isEqualTo(AnnotatedString("OldChild"))
            assertThat(directShowCalls).isEqualTo(0)
            assertThat(childShowCalls).isEqualTo(0)
            assertThat(directClearCalls).isEqualTo(0)
            assertThat(childClearCalls).isEqualTo(0)
        }

        // Unmasking restores translation requests, responses, and show/hide/clear callbacks.
        rule.runOnIdle { isPassword = false }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val collected = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.contentCaptureManager.onCreateVirtualViewTranslationRequests(
                longArrayOf(directVirtualId.toLong(), childVirtualId.toLong()),
                intArrayOf(),
            ) {
                collected.add(it)
            }
            assertThat(collected).hasSize(2)

            val responses =
                LongSparseArray<ViewTranslationResponse?>().apply {
                    put(
                        directVirtualId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0)
                                    .setText("UnmaskedDirect")
                                    .build(),
                            )
                            .build(),
                    )
                    put(
                        childVirtualId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0)
                                    .setText("UnmaskedChild")
                                    .build(),
                            )
                            .build(),
                    )
                }
            androidComposeView.contentCaptureManager.onVirtualViewTranslationResponses(
                androidComposeView.contentCaptureManager,
                responses,
            )
            androidComposeView.contentCaptureManager.onShowTranslation()
        }
        rule.runOnIdle {
            assertThat(directSubstitution).isEqualTo(AnnotatedString("UnmaskedDirect"))
            assertThat(childSubstitution).isEqualTo(AnnotatedString("UnmaskedChild"))
            assertThat(directShowing).isTrue()
            assertThat(childShowing).isTrue()

            androidComposeView.contentCaptureManager.onHideTranslation()
        }
        rule.runOnIdle {
            assertThat(directShowing).isFalse()
            assertThat(childShowing).isFalse()
            androidComposeView.contentCaptureManager.onClearTranslation()
        }
        rule.runOnIdle {
            assertThat(directSubstitution).isNull()
            assertThat(childSubstitution).isNull()
        }
    }

    @Test
    fun addingAndRemovingOuterSemanticsModifier_onNodeWithInnerSemantics_updatesBounds() {
        var hasOuterSemantics by mutableStateOf(false)

        setContentWithFakeSession {
            Layout(
                content = {},
                modifier =
                    (if (hasOuterSemantics) {
                            Modifier.semantics { contentDescription = "Outer" }
                        } else {
                            Modifier
                        })
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width + 24, placeable.height + 32) {
                                placeable.place(12, 16)
                            }
                        }
                        .semantics { text = AnnotatedString("Inner") },
            ) { _, _ ->
                layout(40, 20) {}
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        val nodeId = rule.runOnIdle {
            val node = fakeSession.findNodeByText("Inner")!!
            assertThat(node.bounds).isEqualTo(Rect(12, 16, 52, 36))
            fakeSession.clearEvents()
            node.id
        }

        // Adding an outer semantics modifier shifts boundsCoordinator to the outer layout modifier
        // without triggering a layout pass.
        rule.runOnIdle { hasOuterSemantics = true }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            assertThat(reporter.layoutChangedSinceFlush).isTrue()
            reporter.flush()
            assertThat(fakeSession.activeNodes[nodeId]!!.bounds).isEqualTo(Rect(0, 0, 64, 52))
            assertThat(fakeSession.activeNodes[nodeId]!!.contentDescription).isEqualTo("Outer")
            fakeSession.clearEvents()
        }

        // Removing the outer semantics modifier shifts boundsCoordinator back to the inner one.
        rule.runOnIdle { hasOuterSemantics = false }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            assertThat(reporter.layoutChangedSinceFlush).isTrue()
            reporter.flush()
            assertThat(fakeSession.activeNodes[nodeId]!!.bounds).isEqualTo(Rect(12, 16, 52, 36))
            assertThat(fakeSession.activeNodes[nodeId]!!.contentDescription).isNull()
        }
    }

    @Test
    fun addingAndRemovingOuterSemanticsModifier_acrossTransparentLayer_updatesVisibility() {
        var hasOuterSemantics by mutableStateOf(false)

        setContentWithFakeSession {
            TestColumn {
                Layout(
                    content = {},
                    modifier =
                        (if (hasOuterSemantics) {
                                Modifier.semantics { contentDescription = "OutsideAlpha" }
                            } else {
                                Modifier
                            })
                            .graphicsLayer { alpha = 0f }
                            .semantics { text = AnnotatedString("BehindAlpha") },
                ) { _, _ ->
                    layout(40, 20) {}
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("BehindAlpha")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1) // Only TestColumn
        }

        // Adding outer semantics before graphicsLayer(alpha = 0f) moves boundsCoordinator outside
        // the transparent layer, making the node itself reportable.
        rule.runOnIdle { hasOuterSemantics = true }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            assertThat(reporter.layoutChangedSinceFlush).isTrue()
            reporter.flush()
            assertThat(fakeSession.findNodeByText("BehindAlpha")).isNotNull()
            assertThat(fakeSession.activeNodes).hasSize(2)
        }

        // Removing the outer semantics moves boundsCoordinator back inside graphicsLayer(alpha=0f).
        rule.runOnIdle { hasOuterSemantics = false }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            assertThat(reporter.layoutChangedSinceFlush).isTrue()
            reporter.flush()
            assertThat(fakeSession.findNodeByText("BehindAlpha")).isNull()
            assertThat(fakeSession.activeNodes).hasSize(1)
        }
    }

    @Test
    fun addingAndRemovingSemantics_onSameCoordinator_doesNotTriggerLayoutWalk() {
        var hasExtraSemantics by mutableStateOf(false)

        setContentWithFakeSession {
            TestTextNode(
                text = "SameCoordinator",
                width = 40,
                height = 20,
                modifier =
                    if (hasExtraSemantics) {
                        Modifier.semantics { contentDescription = "Extra" }
                    } else {
                        Modifier
                    },
            )
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("SameCoordinator")).isNotNull()
            fakeSession.clearEvents()
        }

        rule.runOnIdle { hasExtraSemantics = true }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            assertThat(reporter.layoutChangedSinceFlush).isFalse()
            reporter.flush()
            assertThat(fakeSession.findNodeByContentDescription("Extra")).isNotNull()
            fakeSession.clearEvents()
        }

        rule.runOnIdle { hasExtraSemantics = false }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            assertThat(reporter.layoutChangedSinceFlush).isFalse()
            reporter.flush()
            assertThat(fakeSession.findNodeByContentDescription("Extra")).isNull()
        }
    }

    @Test
    fun removingZeroInsetLayoutModifier_refreshesCachedBoundsCoordinator() {
        var hasZeroInsetLayout by mutableStateOf(true)

        setContentWithFakeSession {
            Layout(
                content = {},
                modifier =
                    Modifier.semantics { text = AnnotatedString("ZeroInset") }
                        .then(
                            if (hasZeroInsetLayout) {
                                Modifier.layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                            } else {
                                Modifier
                            }
                        ),
            ) { _, _ ->
                layout(40, 20) {}
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }
        holdScheduledFlushes()

        val (semanticsId, initialCoordinator) =
            rule.runOnIdle {
                val layoutNode = androidComposeView.root.children.single()
                val cached =
                    androidComposeView.contentCaptureManager.v2Reporter.activeNodes[
                            layoutNode.semanticsId]!!
                assertThat(cached.boundsCoordinator)
                    .isNotSameInstanceAs(layoutNode.innerCoordinator)
                assertThat(cached.boundsCoordinator.isAttached).isTrue()
                fakeSession.clearEvents()
                layoutNode.semanticsId to cached.boundsCoordinator
            }

        // Removing the zero-inset layout modifier keeps pixel bounds unchanged, yet
        // removeStaleNodes
        // must still refresh CachedNodeState.boundsCoordinator to the live coordinator.
        rule.runOnIdle { hasZeroInsetLayout = false }
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            reporter.flush()
            val layoutNode = androidComposeView.root.children.single()
            val cached = reporter.activeNodes[semanticsId]!!
            assertThat(fakeSession.events).isEmpty()
            assertThat(cached.boundsCoordinator).isNotSameInstanceAs(initialCoordinator)
            assertThat(cached.boundsCoordinator).isSameInstanceAs(layoutNode.innerCoordinator)
            assertThat(cached.boundsCoordinator.isAttached).isTrue()
        }
    }

    @Test
    fun androidViewInterop_movableContentDirectReparent_doesNotOrphanHostedView() {
        var inSecondBox by mutableStateOf(false)
        lateinit var hostedTextView: TextView

        setContentWithFakeSession {
            val movedInterop = remember {
                movableContentOf {
                    AndroidView(
                        factory = { ctx ->
                            TextView(ctx)
                                .apply {
                                    text = "HostedDirect"
                                    layoutParams = ViewGroup.LayoutParams(60, 30)
                                }
                                .also { hostedTextView = it }
                        }
                    )
                }
            }
            TestColumn {
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "First", width = 40, height = 20)
                    if (!inSecondBox) movedInterop()
                }
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "Second", width = 40, height = 20)
                    if (inSecondBox) movedInterop()
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (holderId, hostedViewId) =
            rule.runOnIdle {
                val holder = hostedTextView.parent as View
                val hId = holder.autofillId
                val vId = hostedTextView.autofillId
                assertThat(fakeSession.activeNodes[hId]!!.parentId)
                    .isEqualTo(fakeSession.findNodeByText("First")!!.parentId)
                // Simulate platform View self-reporting hostedTextView under AndroidViewHolder.
                fakeSession.notifyNodeAppearedOrChanged(
                    id = vId,
                    parentId = hId,
                    left = 0,
                    top = 0,
                    right = 60,
                    bottom = 30,
                    text = "HostedDirect",
                    contentDescription = null,
                    changed = ContentCaptureSessionWrapper.CHANGED_ALL,
                )
                fakeSession.clearEvents()
                hId to vId
            }

        rule.runOnIdle { inSecondBox = true }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val secondBoxId = fakeSession.findNodeByText("Second")!!.parentId
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            assertThat(fakeSession.orphanedChildIds).isEmpty()
            assertThat(fakeSession.rootNodeIds).isEmpty()
            assertThat(fakeSession.activeNodes[holderId]!!.parentId).isEqualTo(secondBoxId)
            assertThat(fakeSession.activeNodes[hostedViewId]!!.parentId).isEqualTo(holderId)
        }
    }

    @Test
    fun androidViewInterop_movableContentAncestorReparent_doesNotOrphanHostedView() {
        var inSecondBox by mutableStateOf(false)
        lateinit var hostedTextView: TextView

        setContentWithFakeSession {
            val movedWrapper = remember {
                movableContentOf {
                    TestBox(width = 80, height = 40) {
                        AndroidView(
                            factory = { ctx ->
                                TextView(ctx)
                                    .apply {
                                        text = "HostedAncestor"
                                        layoutParams = ViewGroup.LayoutParams(60, 30)
                                    }
                                    .also { hostedTextView = it }
                            }
                        )
                    }
                }
            }
            TestColumn {
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "First", width = 40, height = 20)
                    if (!inSecondBox) movedWrapper()
                }
                TestBox(width = 100, height = 50) {
                    TestTextNode(text = "Second", width = 40, height = 20)
                    if (inSecondBox) movedWrapper()
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (wrapperBoxId, holderId, hostedViewId) =
            rule.runOnIdle {
                val holder = hostedTextView.parent as View
                val hId = holder.autofillId
                val vId = hostedTextView.autofillId
                val wrapperId = fakeSession.activeNodes[hId]!!.parentId!!
                assertThat(fakeSession.activeNodes[wrapperId]!!.parentId)
                    .isEqualTo(fakeSession.findNodeByText("First")!!.parentId)
                fakeSession.notifyNodeAppearedOrChanged(
                    id = vId,
                    parentId = hId,
                    left = 0,
                    top = 0,
                    right = 60,
                    bottom = 30,
                    text = "HostedAncestor",
                    contentDescription = null,
                    changed = ContentCaptureSessionWrapper.CHANGED_ALL,
                )
                fakeSession.clearEvents()
                Triple(wrapperId, hId, vId)
            }

        rule.runOnIdle { inSecondBox = true }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            val secondBoxId = fakeSession.findNodeByText("Second")!!.parentId
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            assertThat(fakeSession.orphanedChildIds).isEmpty()
            assertThat(fakeSession.rootNodeIds).isEmpty()
            assertThat(fakeSession.activeNodes[wrapperBoxId]!!.parentId).isEqualTo(secondBoxId)
            assertThat(fakeSession.activeNodes[holderId]!!.parentId).isEqualTo(wrapperBoxId)
            assertThat(fakeSession.activeNodes[hostedViewId]!!.parentId).isEqualTo(holderId)
        }
    }

    @Test
    fun androidViewInterop_reusableContent_reusesHolderInPlaceAndClearsStaleContentDescription() {
        var reuseKey by mutableIntStateOf(1)
        lateinit var hostedTextView: TextView

        setContentWithFakeSession {
            TestBox(width = 100, height = 50) {
                ReusableContent(key = reuseKey) {
                    AndroidView(
                        factory = { ctx ->
                            TextView(ctx)
                                .apply {
                                    text = "HostedReused"
                                    layoutParams = ViewGroup.LayoutParams(60, 30)
                                }
                                .also { hostedTextView = it }
                        },
                        onReset = {},
                        modifier =
                            if (reuseKey == 1) {
                                Modifier.semantics { contentDescription = "InitialCd" }
                            } else {
                                Modifier
                            },
                    )
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (boxId, holderId, hostedViewId) =
            rule.runOnIdle {
                val holder = hostedTextView.parent as View
                val hId = holder.autofillId
                val vId = hostedTextView.autofillId
                val holderNode = fakeSession.activeNodes[hId]!!
                assertThat(holderNode.contentDescription).isEqualTo("InitialCd")
                fakeSession.notifyNodeAppearedOrChanged(
                    id = vId,
                    parentId = hId,
                    left = 0,
                    top = 0,
                    right = 60,
                    bottom = 30,
                    text = "HostedReused",
                    contentDescription = null,
                    changed = ContentCaptureSessionWrapper.CHANGED_ALL,
                )
                fakeSession.clearEvents()
                Triple(holderNode.parentId!!, hId, vId)
            }

        // Reusing AndroidView assigns a new LayoutNode semanticsId while keeping holder.autofillId
        // and hostedTextView.parent === holder. Deferring disappears updates holder in place and
        // clears stale contentDescription to null without orphaning hostedTextView.
        rule.runOnIdle { reuseKey = 2 }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>()).isEmpty()
            assertThat(fakeSession.orphanedChildIds).isEmpty()
            assertThat(fakeSession.rootNodeIds).isEmpty()
            val holderNode = fakeSession.activeNodes[holderId]!!
            assertThat(holderNode.parentId).isEqualTo(boxId)
            assertThat(holderNode.contentDescription).isNull()
            assertThat(fakeSession.activeNodes[hostedViewId]!!.parentId).isEqualTo(holderId)
        }
    }

    @Test
    fun androidViewInterop_reusableContentParentReuse_doesNotOrphanHolderOrHostedView() {
        var reuseKey by mutableIntStateOf(1)
        lateinit var hostedTextView: TextView

        setContentWithFakeSession {
            TestColumn {
                ReusableContent(key = reuseKey) {
                    TestBox(width = 100, height = 50) {
                        AndroidView(
                            factory = { ctx ->
                                TextView(ctx)
                                    .apply {
                                        text = "HostedUnderReusedParent"
                                        layoutParams = ViewGroup.LayoutParams(60, 30)
                                    }
                                    .also { hostedTextView = it }
                            },
                            onReset = {},
                        )
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (oldParentBoxId, holderId, hostedViewId) =
            rule.runOnIdle {
                val holder = hostedTextView.parent as View
                val hId = holder.autofillId
                val vId = hostedTextView.autofillId
                val oldBoxId = fakeSession.activeNodes[hId]!!.parentId!!
                fakeSession.notifyNodeAppearedOrChanged(
                    id = vId,
                    parentId = hId,
                    left = 0,
                    top = 0,
                    right = 60,
                    bottom = 30,
                    text = "HostedUnderReusedParent",
                    contentDescription = null,
                    changed = ContentCaptureSessionWrapper.CHANGED_ALL,
                )
                fakeSession.clearEvents()
                Triple(oldBoxId, hId, vId)
            }

        // Parent TestBox gets a new semanticsId/autofillId while holder keeps holder.autofillId.
        // Holder must reparent to newBox before oldBox disappears so neither holder nor hostedView
        // is orphaned even transiently.
        rule.runOnIdle { reuseKey = 2 }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>())
                .containsExactly(SessionEvent.Disappeared(oldParentBoxId))
            assertThat(fakeSession.orphanedChildIds).isEmpty()
            assertThat(fakeSession.rootNodeIds).isEmpty()
            val newParentBoxId = fakeSession.activeNodes[holderId]!!.parentId!!
            assertThat(newParentBoxId).isNotEqualTo(oldParentBoxId)
            assertThat(fakeSession.activeNodes[hostedViewId]!!.parentId).isEqualTo(holderId)
        }
    }

    @Test
    fun androidViewInterop_removalAndDeactivation_stillEmitsDisappeared() {
        var showInterop by mutableStateOf(true)
        var active by mutableStateOf(true)
        lateinit var removableTextView: TextView
        lateinit var deactivatableTextView: TextView

        setContentWithFakeSession {
            TestColumn {
                TestBox(width = 80, height = 40) {
                    if (showInterop) {
                        AndroidView(
                            factory = { ctx ->
                                TextView(ctx)
                                    .apply {
                                        text = "Removable"
                                        layoutParams = ViewGroup.LayoutParams(60, 30)
                                    }
                                    .also { removableTextView = it }
                            }
                        )
                    }
                }
                TestBox(width = 80, height = 40) {
                    ReusableContentHost(active = active) {
                        AndroidView(
                            factory = { ctx ->
                                TextView(ctx)
                                    .apply {
                                        text = "Deactivatable"
                                        layoutParams = ViewGroup.LayoutParams(60, 30)
                                    }
                                    .also { deactivatableTextView = it }
                            },
                            onReset = {},
                        )
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (removableHolderId, deactivatableHolderId) =
            rule.runOnIdle {
                val rId = (removableTextView.parent as View).autofillId
                val dId = (deactivatableTextView.parent as View).autofillId
                assertThat(fakeSession.activeNodes).containsKey(rId)
                assertThat(fakeSession.activeNodes).containsKey(dId)
                fakeSession.clearEvents()
                rId to dId
            }

        rule.runOnIdle {
            showInterop = false
            active = false
        }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.events.filterIsInstance<SessionEvent.Disappeared>())
                .containsExactly(
                    SessionEvent.Disappeared(removableHolderId),
                    SessionEvent.Disappeared(deactivatableHolderId),
                )
            assertThat(fakeSession.activeNodes).doesNotContainKey(removableHolderId)
            assertThat(fakeSession.activeNodes).doesNotContainKey(deactivatableHolderId)
        }
    }

    @Test
    fun updateTranslationOnAppeared_syncsHoistedSubstitutionOnShowOriginalAndShowTranslated() {
        var showFirst by mutableStateOf(false)
        var firstResult = true
        var showSecond by mutableStateOf(false)
        var secondResult = false

        setContentWithFakeSession {
            TestColumn {
                if (showFirst) {
                    Layout(
                        content = {},
                        modifier =
                            Modifier.semantics {
                                text = AnnotatedString("First")
                                isShowingTextSubstitution = true
                                showTextSubstitution {
                                    firstResult = it
                                    true
                                }
                            },
                    ) { _, _ ->
                        layout(40, 20) {}
                    }
                }
                if (showSecond) {
                    Layout(
                        content = {},
                        modifier =
                            Modifier.semantics {
                                text = AnnotatedString("Second")
                                isShowingTextSubstitution = false
                                showTextSubstitution {
                                    secondResult = it
                                    true
                                }
                            },
                    ) { _, _ ->
                        layout(40, 20) {}
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        // SHOW_ORIGINAL: newly appearing node with isShowingTextSubstitution == true is hidden.
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onHideTranslation()
            showFirst = true
        }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle { assertThat(firstResult).isFalse() }

        // SHOW_TRANSLATED: newly appearing node with isShowingTextSubstitution == false is shown.
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onShowTranslation()
            showSecond = true
        }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle { assertThat(secondResult).isTrue() }
    }

    @Test
    fun updateTranslationOnAppeared_syncsDeactivatedReusableContentHostAcrossPauseAndResume() {
        var active by mutableStateOf(true)
        var showingSubstitution by mutableStateOf(false)

        setContentWithFakeSession {
            TestBox(width = 100, height = 100) {
                ReusableContentHost(active = active) {
                    Layout(
                        content = {},
                        modifier =
                            Modifier.semantics {
                                text = AnnotatedString("Bonjour")
                                textSubstitution = AnnotatedString("Hello")
                                isShowingTextSubstitution = showingSubstitution
                                showTextSubstitution {
                                    showingSubstitution = it
                                    true
                                }
                            },
                    ) { _, _ ->
                        layout(40, 20) {}
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        // 1. Show translation while active -> showingSubstitution becomes true.
        rule.runOnIdle { androidComposeView.contentCaptureManager.onShowTranslation() }
        rule.runOnIdle { assertThat(showingSubstitution).isTrue() }

        // 2. Deactivate, then pause translation (onHideTranslation skips deactivated nodes).
        rule.runOnIdle { active = false }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onHideTranslation()
            assertThat(showingSubstitution).isTrue()
        }

        // 3. Reactivate -> appearNode syncs ShowTextSubstitution(false).
        rule.runOnIdle { active = true }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle { assertThat(showingSubstitution).isFalse() }

        // 4. Deactivate again, resume translation (onShowTranslation skips deactivated nodes).
        rule.runOnIdle { active = false }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onShowTranslation()
            assertThat(showingSubstitution).isFalse()
        }

        // 5. Reactivate -> appearNode syncs ShowTextSubstitution(true).
        rule.runOnIdle { active = true }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle { assertThat(showingSubstitution).isTrue() }
    }

    @Test
    fun updateTranslationOnAppeared_syncsClearedSubtreeWhenUncoveredAfterPauseAndResume() {
        var clearDescendants by mutableStateOf(true)
        var showingSubstitution by mutableStateOf(false)

        setContentWithFakeSession {
            TestBox(
                width = 100,
                height = 60,
                modifier =
                    if (clearDescendants) {
                        Modifier.clearAndSetSemantics { contentDescription = "Cleared" }
                    } else {
                        Modifier.semantics { contentDescription = "Cleared" }
                    },
            ) {
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            text = AnnotatedString("Bonjour")
                            textSubstitution = AnnotatedString("Hello")
                            isShowingTextSubstitution = showingSubstitution
                            showTextSubstitution {
                                showingSubstitution = it
                                true
                            }
                        },
                ) { _, _ ->
                    layout(40, 20) {}
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        // Resume translation while child is cleared -> skipped by forEachSemanticsConfig.
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onShowTranslation()
            assertThat(showingSubstitution).isFalse()
        }

        // Uncovering the child triggers appearNode -> syncs ShowTextSubstitution(true).
        rule.runOnIdle { clearDescendants = false }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle { assertThat(showingSubstitution).isTrue() }

        // Clear again, pause translation while cleared, then uncover -> syncs false.
        rule.runOnIdle { clearDescendants = true }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle {
            androidComposeView.contentCaptureManager.onHideTranslation()
            assertThat(showingSubstitution).isTrue()
        }
        rule.runOnIdle { clearDescendants = false }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle { assertThat(showingSubstitution).isFalse() }
    }

    @Test
    fun updateTranslationOnAppeared_skipsNodeInsideUserInteractionDisabledSubtree() {
        var appeared by mutableStateOf(false)
        var showCalls = 0

        setContentWithFakeSession {
            TestBox(width = 100, height = 60, modifier = Modifier.enableUserInteraction(false)) {
                if (appeared) {
                    Layout(
                        content = {},
                        modifier =
                            Modifier.semantics {
                                text = AnnotatedString("Disabled")
                                textSubstitution = AnnotatedString("Translated")
                                isShowingTextSubstitution = false
                                showTextSubstitution {
                                    showCalls++
                                    true
                                }
                            },
                    ) { _, _ ->
                        layout(40, 20) {}
                    }
                }
            }
        }
        rule.runOnIdle {
            advancePastFlushInterval()
            androidComposeView.contentCaptureManager.onShowTranslation()
            appeared = true
        }
        rule.runOnIdle { advancePastFlushInterval() }

        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("Disabled")).isNotNull()
            assertThat(showCalls).isEqualTo(0)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun interactionBarrier_skipsOccludedNodeInUiTranslation_butKeepsUncoveredAndInsideNodes() {
        var showLateBehind by mutableStateOf(false)
        var uncoveredTranslated: AnnotatedString? = null
        var uncoveredShowing by mutableStateOf(false)
        var occludedTranslated: AnnotatedString? = AnnotatedString("PreExistingOccluded")
        var occludedShowing by mutableStateOf(false)
        var insideTranslated: AnnotatedString? = null
        var insideShowing by mutableStateOf(false)
        var lateBehindShowCalls = 0

        setContentWithFakeSession {
            TestBox(width = 200, height = 200) {
                // Uncovered node at (0, 0)..(40, 40)
                Layout(
                    content = {},
                    modifier =
                        Modifier.semantics {
                            text = AnnotatedString("Uncovered")
                            uncoveredTranslated?.let { textSubstitution = it }
                            isShowingTextSubstitution = uncoveredShowing
                            setTextSubstitution {
                                uncoveredTranslated = it
                                true
                            }
                            showTextSubstitution {
                                uncoveredShowing = it
                                true
                            }
                            clearTextSubstitution {
                                uncoveredShowing = false
                                uncoveredTranslated = null
                                true
                            }
                        },
                ) { _, _ ->
                    layout(40, 40) {}
                }
                // Occluded node at (0, 60)..(40, 100), covered by the barrier at (0, 50)..(100,
                // 150)
                TestBox(childY = 60, width = 200, height = 200) {
                    Layout(
                        content = {},
                        modifier =
                            Modifier.semantics {
                                text = AnnotatedString("Occluded")
                                occludedTranslated?.let { textSubstitution = it }
                                isShowingTextSubstitution = occludedShowing
                                setTextSubstitution {
                                    occludedTranslated = it
                                    true
                                }
                                showTextSubstitution {
                                    occludedShowing = it
                                    true
                                }
                                clearTextSubstitution {
                                    occludedShowing = false
                                    occludedTranslated = null
                                    true
                                }
                            },
                    ) { _, _ ->
                        layout(40, 40) {}
                    }
                    if (showLateBehind) {
                        Layout(
                            content = {},
                            modifier =
                                Modifier.semantics {
                                    text = AnnotatedString("LateBehind")
                                    textSubstitution = AnnotatedString("TranslatedLate")
                                    isShowingTextSubstitution = false
                                    showTextSubstitution {
                                        lateBehindShowCalls++
                                        true
                                    }
                                },
                        ) { _, _ ->
                            layout(40, 40) {}
                        }
                    }
                }
                // Interaction barrier at (0, 50)..(100, 150) containing an interactive child
                TestBox(childY = 50, width = 200, height = 200) {
                    TestBox(width = 100, height = 100, modifier = Modifier.interactionBarrier()) {
                        Layout(
                            content = {},
                            modifier =
                                Modifier.semantics {
                                    text = AnnotatedString("Inside")
                                    insideTranslated?.let { textSubstitution = it }
                                    isShowingTextSubstitution = insideShowing
                                    setTextSubstitution {
                                        insideTranslated = it
                                        true
                                    }
                                    showTextSubstitution {
                                        insideShowing = it
                                        true
                                    }
                                    clearTextSubstitution {
                                        insideShowing = false
                                        insideTranslated = null
                                        true
                                    }
                                },
                        ) { _, _ ->
                            layout(30, 30) {}
                        }
                    }
                }
            }
        }
        rule.runOnIdle { advancePastFlushInterval() }

        val (uncoveredId, occludedId, insideId) =
            rule.runOnIdle {
                val uncovered = fakeSession.findNodeByText("Uncovered")!!
                val occluded = fakeSession.findNodeByText("Occluded")!!
                val inside = fakeSession.findNodeByText("Inside")!!
                Triple(uncovered.virtualId, occluded.virtualId, inside.virtualId)
            }

        // Translation requests and responses skip only the occluded node.
        rule.runOnIdle {
            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.contentCaptureManager.onCreateVirtualViewTranslationRequests(
                longArrayOf(uncoveredId.toLong(), occludedId.toLong(), insideId.toLong()),
                intArrayOf(),
            ) {
                requests.add(it)
            }
            assertThat(
                    requests.map {
                        it?.getValue(ID_TEXT)?.text?.toString()
                    }
                )
                .containsExactly("Uncovered", "Inside")

            val responses =
                LongSparseArray<ViewTranslationResponse?>().apply {
                    put(
                        uncoveredId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0)
                                    .setText("UncoveredTranslated")
                                    .build(),
                            )
                            .build(),
                    )
                    put(
                        occludedId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0)
                                    .setText("OccludedTranslated")
                                    .build(),
                            )
                            .build(),
                    )
                    put(
                        insideId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0)
                                    .setText("InsideTranslated")
                                    .build(),
                            )
                            .build(),
                    )
                }
            androidComposeView.contentCaptureManager.onVirtualViewTranslationResponses(
                androidComposeView.contentCaptureManager,
                responses,
            )
            assertThat(uncoveredTranslated?.text).isEqualTo("UncoveredTranslated")
            assertThat(occludedTranslated?.text).isEqualTo("PreExistingOccluded")
            assertThat(insideTranslated?.text).isEqualTo("InsideTranslated")

            // Show, hide, clear, and updateTranslationOnAppeared skip occluded nodes.
            androidComposeView.contentCaptureManager.onShowTranslation()
            assertThat(uncoveredShowing).isTrue()
            assertThat(occludedShowing).isFalse()
            assertThat(insideShowing).isTrue()

            showLateBehind = true
        }
        rule.runOnIdle { advancePastFlushInterval() }
        rule.runOnIdle {
            assertThat(fakeSession.findNodeByText("LateBehind")).isNotNull()
            assertThat(lateBehindShowCalls).isEqualTo(0)

            androidComposeView.contentCaptureManager.onHideTranslation()
            assertThat(uncoveredShowing).isFalse()
            assertThat(insideShowing).isFalse()

            androidComposeView.contentCaptureManager.onClearTranslation()
            assertThat(uncoveredTranslated).isNull()
            assertThat(occludedTranslated?.text).isEqualTo("PreExistingOccluded")
            assertThat(insideTranslated).isNull()
        }
    }

    private fun setSingleNodeContent(text: String) {
        setContentWithFakeSession {
            TestTextNode(text = text, width = 40, height = 20)
        }
        rule.runOnIdle { advancePastFlushInterval() }
    }

    /**
     * Places its children at [childOffset] and reads the first child's last baseline in measure.
     */
    @Composable
    private fun BaselineReadingParent(childOffset: () -> Int, content: @Composable () -> Unit) {
        Layout(content = content) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            // Only the read matters: it makes the child lay out its children in alignment mode.
            placeables.first()[LastBaseline]
            layout(constraints.maxWidth, constraints.maxHeight) {
                val offset = childOffset()
                placeables.forEach { it.place(offset, offset) }
            }
        }
    }

    /** Wraps its children at (0, 0) behind a padding-like layout modifier. */
    @Composable
    private fun PaddedWrapper(content: @Composable () -> Unit) {
        Layout(
            content = content,
            modifier =
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width + 20, placeable.height + 20) { placeable.place(10, 10) }
                },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(placeables.maxOf { it.width }, placeables.maxOf { it.height }) {
                placeables.forEach { it.place(0, 0) }
            }
        }
    }

    /**
     * A node shaped like a text: its semantics are on the outermost modifier, a layout modifier
     * decides its size from state read during measure, and it reports a last baseline.
     */
    @Composable
    private fun BaselineTextNode(text: String, size: () -> IntSize) {
        Layout(
            content = {},
            modifier =
                Modifier.semantics { this.text = AnnotatedString(text) }
                    .layout { measurable, _ ->
                        val s = size()
                        val placeable = measurable.measure(Constraints.fixed(s.width, s.height))
                        val lines: Map<AlignmentLine, Int> = mapOf(LastBaseline to s.height - 4)
                        layout(s.width, s.height, lines) { placeable.place(0, 0) }
                    },
        ) { _, constraints ->
            layout(constraints.maxWidth, constraints.maxHeight) {}
        }
    }

    @Composable
    private fun TestBox(
        modifier: Modifier = Modifier,
        childX: Int = 0,
        childY: Int = 0,
        width: Int = 100,
        height: Int = 100,
        content: @Composable () -> Unit,
    ) {
        Layout(content = content, modifier = modifier) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(width, height) { placeables.forEach { it.place(childX, childY) } }
        }
    }

    @Composable
    private fun TestColumn(
        modifier: Modifier = Modifier,
        itemX: (Int) -> Int = { 0 },
        itemY: (Int) -> Int = { it * 20 },
        content: @Composable () -> Unit,
    ) {
        Layout(content = content, modifier = modifier) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(200, 200) {
                placeables.forEachIndexed { index, placeable ->
                    placeable.place(itemX(index), itemY(index))
                }
            }
        }
    }

    /**
     * Sets [content] on [rule] and connects its [AndroidComposeView] to [fakeSession]. The fake
     * session is created on the first composition, so it reports [contentCaptureVersion].
     */
    /** Advances the Robolectric clock and runs the main looper tasks that became due. */
    private fun advanceMainLooperBy(millis: Long) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    /**
     * Advances the Robolectric main looper past [ContentCaptureV2Reporter.flushIntervalMillis] so
     * any scheduled v2 flush runs through the production schedule.
     */
    private fun advancePastFlushInterval() {
        advanceMainLooperBy(androidComposeView.contentCaptureManager.v2Reporter.flushIntervalMillis)
    }

    /**
     * Keeps scheduled flushes from running for the rest of the test, so that the test can look at
     * what a change left pending and then flush by hand.
     */
    private fun holdScheduledFlushes() {
        rule.runOnIdle {
            val reporter = androidComposeView.contentCaptureManager.v2Reporter
            reporter.flushIntervalMillis = 3_600_000L
            reporter.cancelScheduledFlush()
        }
    }

    private fun setContentWithFakeSession(
        contentCaptureVersion: Int = ContentCaptureSessionWrapper.VERSION_2,
        content: @Composable () -> Unit,
    ) {
        rule.setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            if (!::fakeSession.isInitialized) {
                fakeSession =
                    FakeContentCaptureSessionWrapper(androidComposeView, contentCaptureVersion)
            }
            androidComposeView.contentCaptureManager.onContentCaptureSession = { fakeSession }
            content()
        }
    }

    @Composable
    private fun TestTextNode(
        text: String,
        width: Int,
        height: Int,
        modifier: Modifier = Modifier,
    ) {
        Layout(
            content = {},
            modifier = modifier.semantics { this.text = AnnotatedString(text) },
        ) { _, _ ->
            layout(width, height) {}
        }
    }
}
