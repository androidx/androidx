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

package androidx.compose.foundation.text.selection

import androidx.collection.longObjectMapOf
import androidx.collection.mutableLongObjectMapOf
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.contextmenu.test.FakeToolbarRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

@OptIn(ExperimentalFoundationApi::class)
@RunWith(JUnit4::class)
class SelectionManagerPositionChangeOptimizationTest {

    private var initialOptimizationFlag: Boolean = true

    private lateinit var registrar: SelectionRegistrarImpl
    private lateinit var manager: SelectionManager
    private lateinit var containerCoordinates: ViewportContainerCoordinates
    private lateinit var toolbarRequester: FakeToolbarRequester

    @Before
    fun setUp() {
        initialOptimizationFlag =
            ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = true
        initManager()
    }

    @After
    fun tearDown() {
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled =
            initialOptimizationFlag
    }

    private fun initManager(viewportSize: IntSize = IntSize(500, 500)) {
        registrar = spy(SelectionRegistrarImpl())
        manager = SelectionManager(registrar)
        containerCoordinates = ViewportContainerCoordinates(size = viewportSize)
        toolbarRequester = FakeToolbarRequester()

        manager.containerLayoutCoordinates = containerCoordinates
        manager.toolbarRequester = toolbarRequester
        manager.onCopyHandler = {}
        manager.hasFocus = true
        manager.isInTouchMode = true
    }

    // region Reorder Correctness (Legacy Parity)

    private data class ObservedSelectionState(
        val rect: Rect?,
        val text: String?,
        val rectAfterSort: Rect?,
        val startHandle: Offset?,
        val endHandle: Offset?,
    )

    private fun observeFourTexts(
        flag: Boolean,
        flushObservedPositionChange: Boolean = false,
        move: (List<PositionedSelectable>) -> List<PositionedSelectable>,
    ): ObservedSelectionState {
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = flag
        initManager(viewportSize = IntSize(500, 1000))
        val texts =
            List(4) { index ->
                createSelectable(
                        id = index + 1L,
                        text = "Text${index + 1}",
                        position = Offset(0f, index * 100f),
                    )
                    .also { registrar.subscribe(it) }
            }
        selectRange(*texts.toTypedArray())
        manager.showSelectionToolbar()
        texts.forEach { registrar.notifyPositionChange(it.selectableId) }
        if (flushObservedPositionChange) {
            manager.onObservedPositionChange()
        }

        move(texts).forEach { registrar.notifyPositionChange(it.selectableId) }
        if (flushObservedPositionChange) {
            manager.onObservedPositionChange()
        }

        val rect = manager.getContentRect()
        val text = manager.getSelectedText()?.text
        return ObservedSelectionState(
            rect = rect,
            text = text,
            rectAfterSort = manager.getContentRect(),
            startHandle = manager.startHandlePosition,
            endHandle = manager.endHandlePosition,
        )
    }

    private val swapFirstTwo: (List<PositionedSelectable>) -> List<PositionedSelectable> =
        { texts ->
            texts[0].moveTo(Offset(0f, 100f))
            texts[1].moveTo(Offset(0f, 0f))
            listOf(texts[1], texts[0])
        }

    private val moveSecondBelowLast: (List<PositionedSelectable>) -> List<PositionedSelectable> =
        { texts ->
            texts[1].moveTo(Offset(0f, 400f))
            listOf(texts[1])
        }

    @Test
    fun positionChange_swapFirstTwo_contentRectMatchesLegacy() {
        val legacy = observeFourTexts(flag = false, move = swapFirstTwo)
        val optimized = observeFourTexts(flag = true, move = swapFirstTwo)
        val coalesced =
            observeFourTexts(flag = true, flushObservedPositionChange = true, move = swapFirstTwo)

        assertThat(optimized).isEqualTo(legacy)
        assertThat(coalesced).isEqualTo(legacy)
    }

    @Test
    fun positionChange_interiorMovesBelowEndAnchor_contentRectMatchesLegacy() {
        val legacy = observeFourTexts(flag = false, move = moveSecondBelowLast)
        val optimized = observeFourTexts(flag = true, move = moveSecondBelowLast)
        val coalesced =
            observeFourTexts(
                flag = true,
                flushObservedPositionChange = true,
                move = moveSecondBelowLast,
            )

        assertThat(optimized).isEqualTo(legacy)
        assertThat(coalesced).isEqualTo(legacy)
    }

    @Test
    fun positionChange_crossedHandles_matchesLegacyRect() {
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = false
        initManager()
        val (legacyTop, legacyMid, legacyBottom) = subscribeThreeSelectables()
        selectRange(legacyBottom, legacyMid, legacyTop, handlesCrossed = true)
        manager.showSelectionToolbar()
        legacyTop.moveTo(Offset(5f, 15f))
        registrar.notifyPositionChange(legacyTop.selectableId)
        val expectedRect = manager.getContentRect()
        val expectedStartHandle = manager.startHandlePosition
        val expectedEndHandle = manager.endHandlePosition

        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = true
        initManager()
        val (optTop, optMid, optBottom) = subscribeThreeSelectables()
        selectRange(optBottom, optMid, optTop, handlesCrossed = true)
        manager.showSelectionToolbar()

        optMid.moveTo(Offset(5f, 115f))
        registrar.notifyPositionChange(optMid.selectableId)
        optTop.moveTo(Offset(5f, 15f))
        registrar.notifyPositionChange(optTop.selectableId)

        assertThat(manager.startHandlePosition).isEqualTo(expectedStartHandle)
        assertThat(manager.endHandlePosition).isEqualTo(expectedEndHandle)
        assertThat(manager.getContentRect()).isEqualTo(expectedRect)
    }

    // endregion

    // region Coalescing & Anchor-Only Handle Updates

    @Test
    fun positionChange_coalescesManyMovesIntoSingleSortAndToolbarUpdate() {
        val selectables =
            List(50) { index ->
                createSelectable(
                        id = index + 1L,
                        text = "Line $index",
                        position = Offset(0f, index * 20f),
                    )
                    .also { registrar.subscribe(it) }
            }
        selectRange(*selectables.toTypedArray())
        manager.showSelectionToolbar()
        clearInvocations(registrar)
        val showsBefore = toolbarRequester.showCount
        val startHandleCallsBefore = selectables.first().handlePositionRequests
        val endHandleCallsBefore = selectables.last().handlePositionRequests

        // Simulate one scroll frame moving all 50 selected Texts.
        selectables.forEach { selectable ->
            selectable.moveTo(selectable.position + Offset(0f, -10f))
            registrar.notifyPositionChange(selectable.selectableId)
        }

        // Before snapshot apply notifications flush the ObserverModifierNode, zero sorts or
        // toolbar updates have run, while handles already updated on the two anchor callbacks.
        verify(registrar, never()).sort(any())
        assertThat(manager.isPositionChangePending).isTrue()
        assertThat(toolbarRequester.showCount).isEqualTo(showsBefore)
        assertThat(selectables.first().handlePositionRequests - startHandleCallsBefore).isEqualTo(2)
        assertThat(selectables.last().handlePositionRequests - endHandleCallsBefore).isEqualTo(2)

        // End-of-frame snapshot apply flushes the coalesced toolbar update once.
        manager.onObservedPositionChange()

        verify(registrar, times(1)).sort(containerCoordinates)
        assertThat(manager.isPositionChangePending).isFalse()
        assertThat(toolbarRequester.showCount - showsBefore).isEqualTo(1)
        assertThat(registrar.sorted).isTrue()
    }

    @Test
    fun positionChange_onMiddleSelectable_doesNotRecomputeHandleOffsets() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        val startHandleCallsBefore = start.handlePositionRequests
        val endHandleCallsBefore = end.handlePositionRequests

        middle.moveTo(Offset(0f, 150f))
        registrar.notifyPositionChange(middle.selectableId)

        assertThat(registrar.sorted).isFalse()
        assertThat(start.handlePositionRequests).isEqualTo(startHandleCallsBefore)
        assertThat(end.handlePositionRequests).isEqualTo(endHandleCallsBefore)
        assertThat(manager.isPositionChangePending).isTrue()
    }

    @Test
    fun positionChange_whenUnfocused_clearsPendingFlagOnObservedFlush() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        manager.hasFocus = false

        middle.moveTo(Offset(0f, 150f))
        registrar.notifyPositionChange(middle.selectableId)
        assertThat(manager.isPositionChangePending).isTrue()

        // Early return in updateSelectionToolbar() due to !hasFocus must still clear pending flag.
        manager.onObservedPositionChange()
        assertThat(manager.isPositionChangePending).isFalse()
    }

    @Test
    fun positionChange_singleSelectableSelection_updatesHandlesAndRect() {
        val single = createSelectable(id = 1L, text = "Hello", position = Offset(0f, 30f))
        registrar.subscribe(single)
        val sel = selection(startId = 1L, startOffset = 0, endId = 1L, endOffset = 5)
        registrar.subselections = longObjectMapOf(1L, sel)
        manager.selection = sel
        manager.showSelectionToolbar()
        val rectBefore = manager.getContentRect()

        single.moveTo(Offset(0f, 60f))
        registrar.notifyPositionChange(1L)
        manager.onObservedPositionChange()

        assertThat(manager.startHandlePosition).isEqualTo(Offset(0f, 60f))
        assertThat(manager.endHandlePosition).isEqualTo(Offset(0f, 60f))
        assertThat(manager.getContentRect()).isNotEqualTo(rectBefore)
        assertThat(toolbarRequester.shown).isTrue()
    }

    // endregion

    // region Decorate-Sort Efficiency & Correctness

    @Test
    fun sort_withFlagEnabled_queriesEachSelectableCoordinatesOncePerSort() {
        val selectables =
            List(50) { index ->
                createSelectable(
                        id = index + 1L,
                        text = "Line $index",
                        position = Offset(0f, (50 - index) * 20f),
                    )
                    .also { registrar.subscribe(it) }
            }
        selectables.forEach { it.coordinatesRequests = 0 }

        val sorted = registrar.sort(containerCoordinates)

        assertThat(sorted.map { it.selectableId }).isEqualTo((50L downTo 1L).toList())
        selectables.forEach { selectable ->
            assertThat(selectable.coordinatesRequests).isEqualTo(1)
        }
    }

    @Test
    fun sort_singleSelectable_skipsCoordinateLookups() {
        val single = createSelectable(id = 1L, text = "Only", position = Offset(0f, 10f))
        registrar.subscribe(single)
        single.coordinatesRequests = 0

        val sorted = registrar.sort(containerCoordinates)

        assertThat(sorted).containsExactly(single)
        assertThat(single.coordinatesRequests).isEqualTo(0)
        assertThat(registrar.sorted).isTrue()
    }

    @Test
    fun sort_inARowLayout_matchesLegacyOrder() {
        val positions =
            listOf(
                Offset(120f, 10f),
                Offset(10f, 12f),
                Offset(10f, 100f),
                Offset(120f, 98f),
            )

        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = false
        val legacyRegistrar = SelectionRegistrarImpl()
        positions.forEachIndexed { i, pos ->
            legacyRegistrar.subscribe(createSelectable(i + 1L, "T$i", pos))
        }
        val legacyOrder = legacyRegistrar.sort(containerCoordinates).map { it.selectableId }

        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = true
        val optRegistrar = SelectionRegistrarImpl()
        positions.forEachIndexed { i, pos ->
            optRegistrar.subscribe(createSelectable(i + 1L, "T$i", pos))
        }
        val optOrder = optRegistrar.sort(containerCoordinates).map { it.selectableId }

        assertThat(optOrder).isEqualTo(legacyOrder)
    }

    // endregion

    // region Anchor Missing & Viewport Edge Cases

    @Test
    fun positionChange_whenStartAnchorUnsubscribed_updatesRectFromRemainingSelectables() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        registrar.unsubscribe(start)
        val rectBefore = manager.getContentRect()

        middle.moveTo(Offset(0f, 130f))
        registrar.notifyPositionChange(middle.selectableId)

        assertThat(manager.getContentRect()).isNotEqualTo(rectBefore)
    }

    @Test
    fun positionChange_whenEndAnchorUnsubscribed_updatesRectFromRemainingSelectables() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        registrar.unsubscribe(end)
        val rectBefore = manager.getContentRect()

        middle.moveTo(Offset(0f, 130f))
        registrar.notifyPositionChange(middle.selectableId)

        assertThat(manager.getContentRect()).isNotEqualTo(rectBefore)
    }

    @Test
    fun positionChange_whenOneAnchorHasNullCoordinates_computesRectFromOtherAnchor() {
        val (start, middle, end) = subscribeThreeSelectables()
        start.layoutCoordinatesToReturn = null
        selectRange(start, middle, end)
        manager.showSelectionToolbar()

        end.moveTo(Offset(0f, 220f))
        registrar.notifyPositionChange(end.selectableId)
        manager.onObservedPositionChange()

        assertThat(toolbarRequester.shown).isTrue()
        assertThat(manager.getContentRect()).isNotNull()
    }

    @Test
    fun positionChange_whenBothAnchorsHaveNullCoordinates_usesRemainingValidSelectableLikeLegacy() {
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = false
        initManager()
        val (legacyStart, legacyMiddle, legacyEnd) = subscribeThreeSelectables()
        selectRange(legacyStart, legacyMiddle, legacyEnd)
        manager.showSelectionToolbar()
        legacyStart.layoutCoordinatesToReturn = null
        legacyEnd.layoutCoordinatesToReturn = null
        registrar.notifyPositionChange(legacyStart.selectableId)
        val expectedRect = manager.getContentRect()
        val expectedShown = toolbarRequester.shown

        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = true
        initManager()
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        start.layoutCoordinatesToReturn = null
        end.layoutCoordinatesToReturn = null
        registrar.notifyPositionChange(start.selectableId)
        manager.onObservedPositionChange()

        assertThat(toolbarRequester.shown).isEqualTo(expectedShown)
        assertThat(manager.getContentRect()).isEqualTo(expectedRect)
    }

    @Test
    fun positionChange_whenAllSelectedHaveNullCoordinates_hidesToolbar() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        assertThat(toolbarRequester.shown).isTrue()

        start.layoutCoordinatesToReturn = null
        middle.layoutCoordinatesToReturn = null
        end.layoutCoordinatesToReturn = null
        registrar.notifyPositionChange(start.selectableId)
        manager.onObservedPositionChange()

        assertThat(toolbarRequester.shown).isFalse()
        assertThat(manager.getContentRect()).isNull()
    }

    @Test
    fun positionChange_scrolledCompletelyOffscreenAndBack_hidesThenShowsToolbar() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        assertThat(toolbarRequester.shown).isTrue()

        // Move entire selection above the viewport [0..500].
        start.moveTo(Offset(0f, -400f))
        middle.moveTo(Offset(0f, -300f))
        end.moveTo(Offset(0f, -200f))
        registrar.notifyPositionChange(start.selectableId)
        registrar.notifyPositionChange(middle.selectableId)
        registrar.notifyPositionChange(end.selectableId)
        manager.onObservedPositionChange()

        assertThat(toolbarRequester.shown).isFalse()

        // Move back into the viewport.
        start.moveTo(Offset(0f, 50f))
        middle.moveTo(Offset(0f, 100f))
        end.moveTo(Offset(0f, 150f))
        registrar.notifyPositionChange(start.selectableId)
        manager.onObservedPositionChange()

        assertThat(toolbarRequester.shown).isTrue()
    }

    // endregion

    // region Order-Free Queries & Feature Flag Disabled

    @Test
    fun isNonEmptySelection_doesNotSortWhenFlagEnabled() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        registrar.sorted = false
        clearInvocations(registrar)

        assertThat(manager.isNonEmptySelection()).isTrue()
        verify(registrar, never()).sort(any())
    }

    @Test
    fun isNonEmptySelection_allSubselectionsCollapsed_returnsFalseWithoutSorting() {
        val (start, middle, end) = subscribeThreeSelectables()
        registrar.subselections =
            longObjectMapOf(
                start.selectableId,
                selection(start.selectableId, 0, start.selectableId, 0),
                middle.selectableId,
                selection(middle.selectableId, 2, middle.selectableId, 2),
                end.selectableId,
                selection(end.selectableId, 5, end.selectableId, 5),
            )
        manager.selection = selection(start.selectableId, 0, end.selectableId, 5)
        registrar.sorted = false
        clearInvocations(registrar)

        assertThat(manager.isNonEmptySelection()).isFalse()
        verify(registrar, never()).sort(any())
    }

    @Test
    fun isNonEmptySelection_worksWithoutContainerCoordinatesWhenFlagEnabled() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.containerLayoutCoordinates = null
        clearInvocations(registrar)

        assertThat(manager.isNonEmptySelection()).isTrue()
        verify(registrar, never()).sort(any())
    }

    @Test
    fun isEntireContainerSelected_doesNotSortWhenFlagEnabled() {
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        registrar.sorted = false
        clearInvocations(registrar)

        assertThat(manager.isEntireContainerSelected()).isTrue()
        verify(registrar, never()).sort(any())

        val extra = createSelectable(id = 99L, text = "Extra", position = Offset(0f, 300f))
        registrar.subscribe(extra)
        clearInvocations(registrar)

        assertThat(manager.isEntireContainerSelected()).isFalse()
        verify(registrar, never()).sort(any())
    }

    @Test
    fun flagDisabled_restoresLegacySortingBehavior() {
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = false
        val (start, middle, end) = subscribeThreeSelectables()
        selectRange(start, middle, end)
        manager.showSelectionToolbar()
        clearInvocations(registrar)

        registrar.notifyPositionChange(middle.selectableId)

        verify(registrar, times(1)).sort(containerCoordinates)

        clearInvocations(registrar)
        registrar.sorted = false
        manager.isNonEmptySelection()
        verify(registrar, times(1)).sort(containerCoordinates)

        clearInvocations(registrar)
        registrar.sorted = false
        manager.isEntireContainerSelected()
        verify(registrar, times(1)).sort(containerCoordinates)
    }

    // endregion

    // region Helpers

    private fun subscribeThreeSelectables():
        Triple<PositionedSelectable, PositionedSelectable, PositionedSelectable> {
        val start = createSelectable(id = 1L, text = "Start", position = Offset(0f, 0f))
        val middle = createSelectable(id = 2L, text = "Mid!!", position = Offset(0f, 100f))
        val end = createSelectable(id = 3L, text = "End!!", position = Offset(0f, 200f))
        registrar.subscribe(start)
        registrar.subscribe(middle)
        registrar.subscribe(end)
        return Triple(start, middle, end)
    }

    private fun selectRange(
        vararg selectables: PositionedSelectable,
        handlesCrossed: Boolean = false,
    ) {
        val first = selectables.first()
        val last = selectables.last()
        val subs = mutableLongObjectMapOf<Selection>()
        selectables.forEach { s ->
            val len = s.getText().length
            subs[s.selectableId] =
                if (handlesCrossed) {
                    selection(s.selectableId, len, s.selectableId, 0, handlesCrossed = true)
                } else {
                    selection(s.selectableId, 0, s.selectableId, len, handlesCrossed = false)
                }
        }
        registrar.subselections = subs
        manager.selection =
            if (handlesCrossed) {
                selection(
                    startId = first.selectableId,
                    startOffset = first.getText().length,
                    endId = last.selectableId,
                    endOffset = 0,
                    handlesCrossed = true,
                )
            } else {
                selection(
                    startId = first.selectableId,
                    startOffset = 0,
                    endId = last.selectableId,
                    endOffset = last.getText().length,
                    handlesCrossed = false,
                )
            }
    }

    private fun selection(
        startId: Long,
        startOffset: Int,
        endId: Long,
        endOffset: Int,
        handlesCrossed: Boolean = false,
    ): Selection =
        Selection(
            start = Selection.AnchorInfo(ResolvedTextDirection.Ltr, startOffset, startId),
            end = Selection.AnchorInfo(ResolvedTextDirection.Ltr, endOffset, endId),
            handlesCrossed = handlesCrossed,
        )

    private fun createSelectable(
        id: Long,
        text: String,
        position: Offset,
    ): PositionedSelectable = PositionedSelectable(id, text, position)

    private class PositionedSelectable(
        id: Long,
        text: String,
        initialPosition: Offset,
        private val delegate: FakeSelectable = FakeSelectable(),
    ) : Selectable by delegate {
        private val coords = PositionedChildCoordinates(initialPosition)

        var coordinatesRequests: Int = 0
        var handlePositionRequests: Int = 0

        var layoutCoordinatesToReturn: LayoutCoordinates?
            get() = delegate.layoutCoordinatesToReturn
            set(value) {
                delegate.layoutCoordinatesToReturn = value
            }

        var position: Offset
            get() = coords.positionInContainer
            private set(value) {
                coords.positionInContainer = value
            }

        init {
            delegate.selectableId = id
            delegate.textToReturn = AnnotatedString(text)
            delegate.layoutCoordinatesToReturn = coords
            delegate.boundingBoxes =
                text.indices.associateWith { charIndex ->
                    Rect(
                        left = charIndex * 10f,
                        top = 0f,
                        right = (charIndex + 1) * 10f,
                        bottom = 20f,
                    )
                }
        }

        override fun getLayoutCoordinates(): LayoutCoordinates? {
            coordinatesRequests++
            return delegate.getLayoutCoordinates()
        }

        override fun getHandlePosition(selection: Selection, isStartHandle: Boolean): Offset {
            handlePositionRequests++
            return delegate.getHandlePosition(selection, isStartHandle)
        }

        fun moveTo(newPosition: Offset) {
            position = newPosition
        }
    }

    private class PositionedChildCoordinates(
        var positionInContainer: Offset,
        override val size: IntSize = IntSize(100, 20),
    ) : LayoutCoordinates {
        override val providedAlignmentLines: Set<AlignmentLine> = emptySet()
        override val parentLayoutCoordinates: LayoutCoordinates? = null
        override val parentCoordinates: LayoutCoordinates? = null
        override val isAttached: Boolean = true

        override fun windowToLocal(relativeToWindow: Offset): Offset =
            relativeToWindow - positionInContainer

        override fun localToWindow(relativeToLocal: Offset): Offset =
            relativeToLocal + positionInContainer

        override fun localToRoot(relativeToLocal: Offset): Offset =
            relativeToLocal + positionInContainer

        override fun localPositionOf(
            sourceCoordinates: LayoutCoordinates,
            relativeToSource: Offset,
        ): Offset = relativeToSource

        override fun localBoundingBoxOf(
            sourceCoordinates: LayoutCoordinates,
            clipBounds: Boolean,
        ): Rect = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())

        override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified
    }

    private class ViewportContainerCoordinates(override val size: IntSize) : LayoutCoordinates {
        override val providedAlignmentLines: Set<AlignmentLine> = emptySet()
        override val parentLayoutCoordinates: LayoutCoordinates? = null
        override val parentCoordinates: LayoutCoordinates? = null
        override val isAttached: Boolean = true

        override fun windowToLocal(relativeToWindow: Offset): Offset = relativeToWindow

        override fun localToWindow(relativeToLocal: Offset): Offset = relativeToLocal

        override fun localToRoot(relativeToLocal: Offset): Offset = relativeToLocal

        override fun localPositionOf(
            sourceCoordinates: LayoutCoordinates,
            relativeToSource: Offset,
        ): Offset =
            if (sourceCoordinates is PositionedChildCoordinates) {
                sourceCoordinates.positionInContainer + relativeToSource
            } else {
                relativeToSource
            }

        override fun localBoundingBoxOf(
            sourceCoordinates: LayoutCoordinates,
            clipBounds: Boolean,
        ): Rect = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())

        override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified
    }

    // endregion
}
