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

package androidx.compose.ui.platform

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.ModifierInfo
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidViewHolder
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [Config.TARGET_SDK])
class AndroidViewsHandlerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val handler = AndroidViewsHandler(context)

    @Test
    fun registerHolder_mapsViewToLayoutInfo() {
        val view = View(context)
        val layoutInfo = FakeLayoutInfo(semanticsId = 5)

        handler.registerHolder(view, layoutInfo)

        assertThat(handler.layoutInfoOf(view)).isSameInstanceAs(layoutInfo)
        assertThat(handler.layoutInfoOf(view)?.semanticsId).isEqualTo(5)
    }

    @Test
    fun layoutInfoOf_reflectsUpdatedSemanticsIdWithoutRekeying() {
        val view = View(context)
        val layoutInfo = FakeLayoutInfo(semanticsId = 5)
        handler.registerHolder(view, layoutInfo)

        layoutInfo.semanticsId = 9

        assertThat(handler.layoutInfoOf(view)).isSameInstanceAs(layoutInfo)
        assertThat(handler.layoutInfoOf(view)?.semanticsId).isEqualTo(9)
    }

    @Test
    fun unregisterHolder_removesLayoutInfo() {
        val view = View(context)
        val layoutInfo = FakeLayoutInfo(semanticsId = 5)
        handler.registerHolder(view, layoutInfo)
        handler.addView(view)

        handler.unregisterHolder(view)

        assertThat(handler.layoutInfoOf(view)).isNull()
    }

    @Test
    fun requestLayout_fromChild_doesNotSetHandlerFlagOrPropagateToParent() {
        var parentRequestLayouts = 0
        val parent =
            object : FrameLayout(context) {
                override fun requestLayout() {
                    parentRequestLayouts++
                    super.requestLayout()
                }
            }
        parent.addView(handler)
        val view = View(context)
        handler.registerHolder(view, FakeLayoutInfo(semanticsId = 5))
        handler.addView(view)
        view.measure(
            MeasureSpec.makeMeasureSpec(20, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(20, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 20, 20)
        parentRequestLayouts = 0

        view.requestLayout()

        assertThat(view.isLayoutRequested).isTrue()
        assertThat(handler.isLayoutRequested).isFalse()
        assertThat(parentRequestLayouts).isEqualTo(0)
    }

    @Test
    fun forceLayout_preservedWhenChildAddedBeforeOnMeasure() {
        var existingMeasureCalls = 0
        val existing =
            object : View(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    existingMeasureCalls++
                    setMeasuredDimension(
                        MeasureSpec.getSize(widthMeasureSpec),
                        MeasureSpec.getSize(heightMeasureSpec),
                    )
                }
            }
        handler.registerHolder(existing, FakeLayoutInfo(semanticsId = 1))
        handler.addView(existing)
        existing.measure(
            MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(30, MeasureSpec.EXACTLY),
        )
        existing.layout(0, 0, 40, 30)
        val rootSpec = MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY)
        handler.measure(rootSpec, rootSpec)
        handler.layout(0, 0, 100, 100)
        existingMeasureCalls = 0

        // Simulate ViewRootImpl.forceLayout() marking handler and existing child, then attaching
        // another child via addView() (which calls handler.requestLayout()) before onMeasure()
        // runs with unchanged root dimensions.
        handler.forceLayout()
        existing.forceLayout()
        val added = View(context)
        handler.registerHolder(added, FakeLayoutInfo(semanticsId = 2))
        handler.addView(added)

        assertThat(handler.isLayoutRequested).isTrue()
        handler.measure(rootSpec, rootSpec)
        handler.layout(0, 0, 100, 100)

        assertThat(existingMeasureCalls).isEqualTo(1)
        assertThat(existing.isLayoutRequested).isFalse()
        assertThat(handler.isLayoutRequested).isFalse()
    }

    @Test
    fun androidViewHolder_requestLayout_requestsLayoutNodeRemeasure() {
        withAndroidComposeView { activity, owner ->
            val innerView = View(activity)
            val holder = createHolder(activity, owner, innerView)
            activity.setContentView(owner)
            owner.root.insertAt(0, holder.layoutNode)
            owner.measure(
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
            )
            owner.layout(0, 0, 100, 100)
            shadowOf(activity.mainLooper).idle()
            check(!owner.hasPendingMeasureOrLayout)
            check(!holder.layoutNode.measurePending)
            check(!holder.isLayoutRequested)

            innerView.requestLayout()

            assertThat(holder.isLayoutRequested).isTrue()
            assertThat(holder.layoutNode.measurePending).isTrue()
            assertThat(owner.hasPendingMeasureOrLayout).isTrue()
        }
    }

    @Test
    fun androidViewHolder_requestLayout_whileDetachedFromParent_doesNotRequestLayoutNodeRemeasure() {
        withAndroidComposeView { activity, owner ->
            val innerView = View(activity)
            val holder = createHolder(activity, owner, innerView)
            activity.setContentView(owner)
            owner.root.insertAt(0, holder.layoutNode)
            owner.measure(
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
            )
            owner.layout(0, 0, 100, 100)
            shadowOf(activity.mainLooper).idle()
            check(!owner.hasPendingMeasureOrLayout)
            check(!holder.layoutNode.measurePending)
            check(!holder.isLayoutRequested)

            val parent = holder.parent as ViewGroup
            parent.removeView(holder)
            holder.requestLayout()

            assertThat(holder.layoutNode.measurePending).isFalse()
            assertThat(owner.hasPendingMeasureOrLayout).isFalse()

            // Re-adding calls setLayoutParams() -> requestLayout() before assignParent(), which
            // must also not invalidate Compose measurement.
            parent.addView(holder)

            assertThat(holder.layoutNode.measurePending).isFalse()
            assertThat(owner.hasPendingMeasureOrLayout).isFalse()

            holder.layout(holder.left, holder.top, holder.right, holder.bottom)
            check(!holder.isLayoutRequested)
            innerView.requestLayout()

            assertThat(holder.layoutNode.measurePending).isTrue()
            assertThat(owner.hasPendingMeasureOrLayout).isTrue()
        }
    }

    @Test
    fun onMeasure_remeasuresPlainViewChild() {
        var measureCalls = 0
        var lastWidthSpec = 0
        var lastHeightSpec = 0
        var layoutCalls = 0
        var lastBounds = emptyList<Int>()
        val view =
            object : View(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    measureCalls++
                    lastWidthSpec = widthMeasureSpec
                    lastHeightSpec = heightMeasureSpec
                    setMeasuredDimension(
                        MeasureSpec.getSize(widthMeasureSpec),
                        MeasureSpec.getSize(heightMeasureSpec),
                    )
                }

                override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                    layoutCalls++
                    lastBounds = listOf(l, t, r, b)
                }
            }
        val expectedWidthSpec = MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY)
        val expectedHeightSpec = MeasureSpec.makeMeasureSpec(30, MeasureSpec.EXACTLY)
        view.measure(expectedWidthSpec, expectedHeightSpec)
        view.layout(10, 20, 50, 50)
        handler.registerHolder(view, FakeLayoutInfo(semanticsId = 5))
        handler.addView(view)
        measureCalls = 0
        layoutCalls = 0
        view.forceLayout()

        handler.measure(
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )

        assertThat(measureCalls).isEqualTo(1)
        assertThat(lastWidthSpec).isEqualTo(expectedWidthSpec)
        assertThat(lastHeightSpec).isEqualTo(expectedHeightSpec)

        handler.layout(0, 0, 100, 100)

        assertThat(layoutCalls).isEqualTo(1)
        assertThat(lastBounds).containsExactly(10, 20, 50, 50).inOrder()
        assertThat(view.isLayoutRequested).isFalse()
    }

    @Test
    fun onMeasure_skipsChildThatDidNotRequestLayout() {
        var measureCalls = 0
        val view =
            object : View(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    measureCalls++
                    setMeasuredDimension(
                        MeasureSpec.getSize(widthMeasureSpec),
                        MeasureSpec.getSize(heightMeasureSpec),
                    )
                }
            }
        handler.registerHolder(view, FakeLayoutInfo(semanticsId = 5))
        handler.addView(view)
        view.measure(
            MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(30, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 40, 30)
        check(!view.isLayoutRequested)
        measureCalls = 0

        handler.measure(
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )

        assertThat(measureCalls).isEqualTo(0)
    }

    @Test
    fun onMeasure_remeasuresChildWithLayoutRequestedEvenWhenHandlerNotLayoutRequested() {
        var forcedViewMeasureCalls = 0
        val forcedView =
            object : View(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    forcedViewMeasureCalls++
                    setMeasuredDimension(
                        MeasureSpec.getSize(widthMeasureSpec),
                        MeasureSpec.getSize(heightMeasureSpec),
                    )
                }
            }
        handler.registerHolder(forcedView, FakeLayoutInfo(semanticsId = 5))
        handler.addView(forcedView)
        forcedView.measure(
            MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(30, MeasureSpec.EXACTLY),
        )
        forcedView.layout(0, 0, 40, 30)
        handler.measure(
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
        )
        handler.layout(0, 0, 100, 100)
        forcedViewMeasureCalls = 0

        // requestLayout() on the child calls handler.requestLayout(), which does not call super
        // so handler.isLayoutRequested stays false while forcedView.isLayoutRequested is true.
        forcedView.requestLayout()
        check(!handler.isLayoutRequested)
        check(forcedView.isLayoutRequested)

        // Host measures handler with a new size so handler.onMeasure runs despite
        // !isLayoutRequested.
        handler.measure(
            MeasureSpec.makeMeasureSpec(120, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(120, MeasureSpec.EXACTLY),
        )
        handler.layout(0, 0, 120, 120)

        assertThat(forcedViewMeasureCalls).isEqualTo(1)
        assertThat(forcedView.isLayoutRequested).isFalse()
    }

    @Test
    fun externalMeasure_androidViewHolder_reusesSavedComposeMeasureSpecs() {
        withAndroidComposeView { activity, owner ->
            val recordedWidthSpecs = mutableListOf<Int>()
            val recordedHeightSpecs = mutableListOf<Int>()
            var innerLayoutCalls = 0
            val innerView =
                object : View(activity) {
                        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                            recordedWidthSpecs += widthMeasureSpec
                            recordedHeightSpecs += heightMeasureSpec
                            setMeasuredDimension(60, 40)
                        }

                        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                            innerLayoutCalls++
                        }
                    }
                    .apply {
                        layoutParams =
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                    }
            val (localHandler, holder) = createRegisteredHolder(activity, owner, innerView)

            // Initial Compose measure with AT_MOST specs (WRAP_CONTENT + bounded max constraints).
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(
                    emptyList(),
                    Constraints(minWidth = 0, maxWidth = 200, minHeight = 0, maxHeight = 150),
                )
            }
            holder.layout(0, 0, holder.measuredWidth, holder.measuredHeight)
            val expectedComposeWidthSpec = MeasureSpec.makeMeasureSpec(200, MeasureSpec.AT_MOST)
            val expectedComposeHeightSpec = MeasureSpec.makeMeasureSpec(150, MeasureSpec.AT_MOST)
            assertThat(recordedWidthSpecs).containsExactly(expectedComposeWidthSpec)
            assertThat(recordedHeightSpecs).containsExactly(expectedComposeHeightSpec)

            recordedWidthSpecs.clear()
            recordedHeightSpecs.clear()
            innerLayoutCalls = 0

            // Simulate ViewRootImpl.forceLayout() recursively marking the handler, holder, and
            // inner view, followed by AndroidViewsHandler.onMeasure calling holder.remeasure().
            localHandler.forceLayout()
            holder.forceLayout()
            innerView.forceLayout()
            localHandler.measure(
                MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(150, MeasureSpec.EXACTLY),
            )
            localHandler.layout(0, 0, 200, 150)

            // Inner view must be remeasured with Compose's saved AT_MOST specs, not EXACTLY.
            assertThat(recordedWidthSpecs).containsExactly(expectedComposeWidthSpec)
            assertThat(recordedHeightSpecs).containsExactly(expectedComposeHeightSpec)
            assertThat(innerLayoutCalls).isEqualTo(1)
            assertThat(holder.isLayoutRequested).isFalse()
            assertThat(innerView.isLayoutRequested).isFalse()

            // A subsequent Compose measure with EXACTLY(60, 40) runs cleanly without cache
            // interference from forced-layout remeasurement.
            recordedWidthSpecs.clear()
            recordedHeightSpecs.clear()
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(emptyList(), Constraints.fixed(60, 40))
            }
            assertThat(recordedWidthSpecs)
                .containsExactly(MeasureSpec.makeMeasureSpec(60, MeasureSpec.EXACTLY))
            assertThat(recordedHeightSpecs)
                .containsExactly(MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY))
        }
    }

    @Test
    fun externalMeasure_unmeasuredAndroidViewHolder_skipsInnerViewMeasureAndLayout() {
        withAndroidComposeView { activity, owner ->
            var innerMeasureCalls = 0
            var innerLayoutCalls = 0
            val innerView =
                object : View(activity) {
                    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                        innerMeasureCalls++
                        setMeasuredDimension(
                            MeasureSpec.getSize(widthMeasureSpec),
                            MeasureSpec.getSize(heightMeasureSpec),
                        )
                    }

                    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                        innerLayoutCalls++
                    }
                }
            val (localHandler, holder) = createRegisteredHolder(activity, owner, innerView)

            // External forced layout before Compose has measured the holder.
            holder.forceLayout()
            localHandler.forceLayout()
            localHandler.measure(
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY),
            )
            localHandler.layout(0, 0, 100, 100)

            assertThat(innerMeasureCalls).isEqualTo(0)
            assertThat(innerLayoutCalls).isEqualTo(0)

            // Subsequent first Compose measure (even at 0x0) must still measure and lay out inner.
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(emptyList(), Constraints.fixed(0, 0))
            }
            holder.layout(0, 0, 0, 0)

            assertThat(innerMeasureCalls).isEqualTo(1)
            assertThat(innerLayoutCalls).isEqualTo(1)
        }
    }

    @Test
    fun composeResizeAfterInitialForcedLayoutPass_doesNotDoubleMeasureOrSetForceLayout() {
        withAndroidComposeView { activity, owner ->
            var innerMeasureCalls = 0
            val innerView =
                object : View(activity) {
                        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                            innerMeasureCalls++
                            setMeasuredDimension(60, 40)
                        }
                    }
                    .apply {
                        layoutParams =
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                    }
            val (localHandler, holder) = createRegisteredHolder(activity, owner, innerView)

            // Frame 1: Compose measures first while holder still has PFLAG_FORCE_LAYOUT from init,
            // then AndroidViewsHandler.onMeasure runs in the same host onMeasure pass and calls
            // holder.remeasure() before layout clears PFLAG_FORCE_LAYOUT.
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(
                    emptyList(),
                    Constraints(minWidth = 0, maxWidth = 200, minHeight = 0, maxHeight = 150),
                )
            }
            localHandler.measure(
                MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(150, MeasureSpec.EXACTLY),
            )
            holder.layout(0, 0, holder.measuredWidth, holder.measuredHeight)
            localHandler.layout(0, 0, 200, 150)
            assertThat(holder.isLayoutRequested).isFalse()

            // Subsequent host resizes must not call forceLayout() or trigger a second measure from
            // AndroidViewsHandler.onMeasure().
            for (maxSize in listOf(250, 300, 350)) {
                innerMeasureCalls = 0
                holder.layoutNode.measurePolicy.run {
                    TestMeasureScope.measure(
                        emptyList(),
                        Constraints(
                            minWidth = 0,
                            maxWidth = maxSize,
                            minHeight = 0,
                            maxHeight = maxSize,
                        ),
                    )
                }
                assertThat(holder.isLayoutRequested).isFalse()
                localHandler.measure(
                    MeasureSpec.makeMeasureSpec(maxSize, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(maxSize, MeasureSpec.EXACTLY),
                )
                holder.layout(0, 0, holder.measuredWidth, holder.measuredHeight)
                localHandler.layout(0, 0, maxSize, maxSize)
                assertThat(innerMeasureCalls).isEqualTo(1)
            }
        }
    }

    @Test
    fun intrinsicAndCollidingUnplacedMeasure_doNotLeaveLayoutRequestedOrBlockRequestLayout() {
        withAndroidComposeView { activity, owner ->
            val recordedWidthSpecs = mutableListOf<Int>()
            val innerView = createIntrinsicRecordingView(activity, recordedWidthSpecs)
            val (localHandler, holder) = createRegisteredHolder(activity, owner, innerView)

            // Frame 1: Compose measures with AT_MOST(200, 150), then AndroidViewsHandler.onMeasure
            // runs holder.remeasure() before layout clears PFLAG_FORCE_LAYOUT.
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(
                    emptyList(),
                    Constraints(minWidth = 0, maxWidth = 200, minHeight = 0, maxHeight = 150),
                )
            }
            localHandler.measure(
                MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(150, MeasureSpec.EXACTLY),
            )
            holder.layout(0, 0, holder.measuredWidth, holder.measuredHeight)
            localHandler.layout(0, 0, 200, 150)
            assertThat(holder.isLayoutRequested).isFalse()

            // Intrinsic query (no layout follows) must not leave isLayoutRequested set.
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.minIntrinsicWidth(emptyList(), 150)
            }
            assertThat(holder.isLayoutRequested).isFalse()

            // Unplaced/lookahead colliding Compose measure (EXACTLY 60x40 via MATCH_PARENT +
            // minWidth=0 so setMinimumWidth doesn't call requestLayout(), no layout follows) must
            // still measure innerView with EXACTLY(60) and leave isLayoutRequested == false.
            innerView.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            innerView.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
            assertThat(holder.isLayoutRequested).isFalse()
            recordedWidthSpecs.clear()
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(
                    emptyList(),
                    Constraints(minWidth = 0, maxWidth = 60, minHeight = 0, maxHeight = 40),
                )
            }
            assertThat(recordedWidthSpecs)
                .containsExactly(MeasureSpec.makeMeasureSpec(60, MeasureSpec.EXACTLY))
            assertThat(holder.isLayoutRequested).isFalse()

            // Because isLayoutRequested is false, innerView.requestLayout() must propagate to
            // holder (and would not be blocked by a stuck PFLAG_FORCE_LAYOUT on holder).
            innerView.requestLayout()
            assertThat(holder.isLayoutRequested).isTrue()
            assertThat(localHandler.isLayoutRequested).isFalse()
        }
    }

    @Test
    fun sameSpecComposeRemeasureAfterIntrinsic_deferredLayoutOnMeasureUsesComposeSpecs() {
        withAndroidComposeView { activity, owner ->
            val recordedWidthSpecs = mutableListOf<Int>()
            val innerView = createIntrinsicRecordingView(activity, recordedWidthSpecs)
            val (localHandler, holder) = createRegisteredHolder(activity, owner, innerView)

            // Frame 1: Compose AT_MOST(200, 150) cached, then AndroidViewsHandler.onMeasure calls
            // holder.remeasure() with the same specs.
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(
                    emptyList(),
                    Constraints(minWidth = 0, maxWidth = 200, minHeight = 0, maxHeight = 150),
                )
            }
            localHandler.measure(
                MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(150, MeasureSpec.EXACTLY),
            )
            holder.layout(0, 0, holder.measuredWidth, holder.measuredHeight)
            localHandler.layout(0, 0, 200, 150)

            // Frame 2: An intrinsic query changes lastWidthMeasureSpec to UNSPECIFIED, then
            // Compose measures again with AT_MOST(200, 150) which hits mMeasureCache and defers
            // onMeasure to View.layout() via PFLAG3_MEASURE_NEEDED_BEFORE_LAYOUT.
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.minIntrinsicWidth(emptyList(), 150)
            }
            recordedWidthSpecs.clear()
            holder.layoutNode.measurePolicy.run {
                TestMeasureScope.measure(
                    emptyList(),
                    Constraints(minWidth = 0, maxWidth = 200, minHeight = 0, maxHeight = 150),
                )
            }
            holder.layout(0, 0, holder.measuredWidth, holder.measuredHeight)

            // Deferred onMeasure inside View.layout() must measure with AT_MOST(200) rather than
            // the stale UNSPECIFIED spec from the intrinsic query.
            assertThat(recordedWidthSpecs)
                .containsExactly(MeasureSpec.makeMeasureSpec(200, MeasureSpec.AT_MOST))
        }
    }

    @Test
    fun layoutChildViewsIfNeeded_doesNotLayOutUnmeasuredAndroidViewHolder() {
        withAndroidComposeView { activity, owner ->
            var innerLayoutCalls = 0
            val innerView =
                object : View(activity) {
                    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                        innerLayoutCalls++
                        super.onLayout(changed, l, t, r, b)
                    }
                }
            val holder = createHolder(activity, owner, innerView)
            // Parent node intentionally skips measuring and placing its children, leaving the
            // attached AndroidViewHolder unmeasured with isLayoutRequested == true.
            val unplacingParent =
                LayoutNode().apply {
                    measurePolicy = MeasurePolicy { _, constraints ->
                        layout(constraints.maxWidth, constraints.maxHeight) {}
                    }
                }
            activity.setContentView(owner)
            owner.root.insertAt(0, unplacingParent)
            unplacingParent.insertAt(0, holder.layoutNode)
            val spec = MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY)
            owner.measure(spec, spec)
            owner.layout(0, 0, 100, 100)
            shadowOf(activity.mainLooper).idle()
            assertThat(holder.isLayoutRequested).isTrue()

            // Trigger measureAndLayout -> layoutChildViewsIfNeeded on a subsequent pass.
            unplacingParent.requestRemeasure()
            owner.measureAndLayout(sendPointerUpdate = false)

            assertThat(innerLayoutCalls).isEqualTo(0)
        }
    }

    @Test
    fun goneOnFirstMeasure_afterForceLayout_becomingVisibleTriggersRemeasure() {
        withAndroidComposeView { activity, owner ->
            var innerMeasureCalls = 0
            val innerView =
                object : View(activity) {
                        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                            innerMeasureCalls++
                            setMeasuredDimension(40, 30)
                        }
                    }
                    .apply { visibility = View.GONE }
            val holder = createHolder(activity, owner, innerView)
            activity.setContentView(owner)
            owner.root.insertAt(0, holder.layoutNode)
            val spec = MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY)
            owner.measure(spec, spec)
            owner.layout(0, 0, 100, 100)
            shadowOf(activity.mainLooper).idle()
            assertThat(innerMeasureCalls).isEqualTo(0)
            assertThat(holder.isLayoutRequested).isFalse()
            assertThat(holder.layoutNode.measurePending).isFalse()

            // Simulate a ViewRootImpl forceLayout() pass while innerView is still GONE.
            owner.forceLayout()
            checkNotNull(owner.androidViewsHandler).forceLayout()
            holder.forceLayout()
            innerView.forceLayout()
            owner.measure(spec, spec)
            owner.layout(0, 0, 100, 100)
            assertThat(innerMeasureCalls).isEqualTo(0)
            assertThat(holder.isLayoutRequested).isFalse()

            // Switching to VISIBLE must now propagate requestLayout() to LayoutNode.
            innerView.visibility = View.VISIBLE
            assertThat(holder.isLayoutRequested).isTrue()
            assertThat(holder.layoutNode.measurePending).isTrue()
            assertThat(owner.hasPendingMeasureOrLayout).isTrue()

            owner.measureAndLayout()
            assertThat(innerMeasureCalls).isGreaterThan(0)
            assertThat(holder.measuredWidth).isEqualTo(40)
            assertThat(holder.measuredHeight).isEqualTo(30)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun semanticsIdToView_respectsDelayAndroidViewsHandlerCreationFlag() {
        fun ViewGroup.hasAndroidViewsHandler(): Boolean =
            (0 until childCount).any { getChildAt(it) is AndroidViewsHandler }

        val previous = AndroidComposeUiFlags.isDelayAndroidViewsHandlerCreationEnabled
        try {
            AndroidComposeUiFlags.isDelayAndroidViewsHandlerCreationEnabled = true
            withAndroidComposeView { _, owner ->
                assertThat(owner.hasAndroidViewsHandler()).isFalse()
                assertThat(owner.semanticsIdToView(0)).isNull()
                assertThat(owner.hasAndroidViewsHandler()).isFalse()
            }

            AndroidComposeUiFlags.isDelayAndroidViewsHandlerCreationEnabled = false
            withAndroidComposeView { _, owner ->
                assertThat(owner.hasAndroidViewsHandler()).isFalse()
                assertThat(owner.semanticsIdToView(0)).isNull()
                assertThat(owner.hasAndroidViewsHandler()).isTrue()
            }
        } finally {
            AndroidComposeUiFlags.isDelayAndroidViewsHandlerCreationEnabled = previous
        }
    }

    private fun withAndroidComposeView(block: (ComponentActivity, AndroidComposeView) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val recomposer = Recomposer(Dispatchers.Unconfined)
        try {
            val activity = controller.get()
            val owner =
                AndroidComposeView(
                    activity,
                    ComposeViewContext(
                        view = activity.window.decorView,
                        compositionContext = recomposer,
                        lifecycleOwner = activity,
                        savedStateRegistryOwner = activity,
                    ),
                )
            block(activity, owner)
        } finally {
            recomposer.cancel()
            controller.destroy()
        }
    }

    private fun createHolder(
        activity: ComponentActivity,
        owner: AndroidComposeView,
        innerView: View,
    ): AndroidViewHolder =
        AndroidViewHolder(
            context = activity,
            parentContext = null,
            compositeKeyHash = 0,
            dispatcher = NestedScrollDispatcher(),
            view = innerView,
            owner = owner,
        )

    private data class RegisteredHolder(
        val handler: AndroidViewsHandler,
        val holder: AndroidViewHolder,
    )

    private fun createRegisteredHolder(
        activity: ComponentActivity,
        owner: AndroidComposeView,
        innerView: View,
    ): RegisteredHolder {
        val holder = createHolder(activity, owner, innerView)
        val localHandler = AndroidViewsHandler(activity)
        localHandler.registerHolder(holder, FakeLayoutInfo(semanticsId = 1))
        localHandler.addView(holder)
        return RegisteredHolder(localHandler, holder)
    }

    private fun createIntrinsicRecordingView(
        activity: ComponentActivity,
        recordedWidthSpecs: MutableList<Int>,
    ): View =
        object : View(activity) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    recordedWidthSpecs += widthMeasureSpec
                    val width =
                        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                            80
                        } else {
                            60
                        }
                    setMeasuredDimension(width, 40)
                }
            }
            .apply {
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
            }

    private object TestMeasureScope : MeasureScope {
        override val density: Float = 1f
        override val fontScale: Float = 1f
        override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

        override fun layout(
            width: Int,
            height: Int,
            alignmentLines: Map<AlignmentLine, Int>,
            rulers: (RulerScope.() -> Unit)?,
            placementBlock: Placeable.PlacementScope.() -> Unit,
        ): MeasureResult =
            object : MeasureResult {
                override val width: Int = width
                override val height: Int = height
                override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

                override fun placeChildren() {}
            }
    }

    private class FakeLayoutInfo(override var semanticsId: Int) : LayoutInfo {
        override fun getModifierInfo(): List<ModifierInfo> = emptyList()

        override val width: Int = 0
        override val height: Int = 0
        override val coordinates: LayoutCoordinates
            get() = error("Unused in AndroidViewsHandlerTest")

        override val isPlaced: Boolean = true
        override val parentInfo: LayoutInfo? = null
        override val density: Density = Density(1f)
        override val layoutDirection: LayoutDirection = LayoutDirection.Ltr
        override val viewConfiguration: ViewConfiguration
            get() = error("Unused in AndroidViewsHandlerTest")

        override val isAttached: Boolean = true
    }
}
