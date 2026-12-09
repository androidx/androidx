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

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.contextmenu.test.FakeToolbarRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression tests for b/574569488.
 *
 * While a selection spans many Texts in a lazy list, each scroll frame moves every selected Text.
 * Each moved Text notifies [SelectionRegistrarImpl] of its position change. [SelectionManager] must
 * coalesce toolbar updates to at most one sort per scroll frame rather than sorting once per moved
 * Text, and must keep the toolbar content rect accurate when selected items reorder.
 */
@OptIn(ExperimentalFoundationApi::class)
@LargeTest
@RunWith(AndroidJUnit4::class)
class SelectionContainerLazyScrollTest {
    @get:Rule val rule = createComposeRule()

    private val listState = LazyListState()
    private val selectionState = SelectionState()
    private lateinit var registrar: SelectionRegistrarImpl
    private var spyCoordinates: LayoutCoordinates? = null
    private var initialAutoScrollFlag = false
    private var initialOptimizationFlag = false

    @Before
    fun setUp() {
        initialAutoScrollFlag = ComposeFoundationFlags.isSelectionAutoScrollEnabled
        initialOptimizationFlag =
            ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled
        // Selected lazy items stay composed (pinned) only when this flag is on.
        ComposeFoundationFlags.isSelectionAutoScrollEnabled = true
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = true
    }

    @After
    fun tearDown() {
        ComposeFoundationFlags.isSelectionAutoScrollEnabled = initialAutoScrollFlag
        ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled =
            initialOptimizationFlag
    }

    @Test
    fun scrollingWithManySelectedTexts_doesNotSortSelectablesPerSelectedText() {
        rule.setContent {
            SelectionContainer(state = selectionState) {
                registrar = LocalSelectionRegistrar.current as SelectionRegistrarImpl
                Column {
                    Box(Modifier.fillMaxWidth().height(1.dp).onPlaced { spyCoordinates = it })
                    LazyColumn(state = listState, modifier = Modifier.height(ListHeight)) {
                        items(5000) { BasicText("Line $it") }
                    }
                }
            }
        }

        // Each decorate-sort asks every registered selectable for its coordinates once.
        val spy = rule.runOnIdle {
            CoordinatesCountingSelectable(registrar.nextSelectableId()) { spyCoordinates }
                .also { registrar.subscribe(it) }
        }

        val selectedTexts = selectAtLeast(SelectedTextCount)
        assertThat(selectedTexts).isAtLeast(SelectedTextCount)

        rule.runOnIdle { spy.coordinatesRequests = 0 }
        repeat(ScrollFrames) { frame ->
            // Scroll back and forth so the set of composed items stays the same.
            val delta = if (frame % 2 == 0) 10f else -10f
            rule.runOnIdle { listState.dispatchRawDelta(delta) }
        }
        rule.waitForIdle()

        assertWithMessage(
                "Coordinate requests to one selectable over $ScrollFrames scroll frames " +
                    "while $selectedTexts Texts are selected"
            )
            .that(spy.coordinatesRequests)
            .isAtMost(ScrollFrames)

        // Copying after scrolling must return all selected texts in visual order.
        val selected = rule.runOnIdle {
            requireNotNull(selectionState.manager?.getSelectedText()).text
        }
        assertThat(selected)
            .isEqualTo((0 until selectedTexts).joinToString(separator = "\n") { "Line $it" })
    }

    @Test
    fun reorderingSelectedLazyColumnItems_updatesContentRectToMatchLegacy() {
        var items by mutableStateOf(listOf(0, 1, 2, 3))
        var useOptimized by mutableStateOf(false)
        val localSelectionState = SelectionState()

        rule.setContent {
            ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = useOptimized
            SelectionContainer(state = localSelectionState) {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(ListHeight)) {
                    items(items = items, key = { it }) { id -> BasicText("Line $id") }
                }
            }
        }

        // Measure expected legacy rect after swapping the first two keyed items.
        rule.runOnIdle {
            localSelectionState.selectAll()
            localSelectionState.manager?.showSelectionToolbar()
        }
        val rectBeforeSwap = rule.runOnIdle { localSelectionState.manager?.getContentRect() }
        assertThat(rectBeforeSwap).isNotNull()

        rule.runOnIdle { items = listOf(1, 0, 2, 3) }
        val legacyRectAfterSwap = rule.runOnIdle { localSelectionState.manager?.getContentRect() }

        // Reset, enable optimization, and repeat the exact same swap.
        rule.runOnIdle {
            localSelectionState.clear()
            items = listOf(0, 1, 2, 3)
            useOptimized = true
            ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled = true
        }
        rule.runOnIdle {
            localSelectionState.selectAll()
            localSelectionState.manager?.showSelectionToolbar()
        }
        rule.runOnIdle { items = listOf(1, 0, 2, 3) }
        val optimizedRectAfterSwap = rule.runOnIdle {
            localSelectionState.manager?.getContentRect()
        }
        val selectedTextAfterSwap = rule.runOnIdle {
            localSelectionState.manager?.getSelectedText()?.text
        }

        assertThat(optimizedRectAfterSwap).isEqualTo(legacyRectAfterSwap)
        assertThat(selectedTextAfterSwap).isEqualTo("Line 1\nLine 0\nLine 2\nLine 3")
    }

    @Test
    fun scrollingSelectionOffscreenAndBack_hidesAndReshowsToolbar() {
        val localListState = LazyListState()
        val localSelectionState = SelectionState()
        val fakeToolbarRequester = FakeToolbarRequester()

        rule.setContent {
            SelectionContainer(state = localSelectionState) {
                LazyColumn(
                    state = localListState,
                    modifier = Modifier.fillMaxWidth().height(ListHeight),
                ) {
                    items(200) { id -> BasicText("Line $id") }
                }
            }
        }

        rule.runOnIdle {
            val manager = requireNotNull(localSelectionState.manager)
            manager.toolbarRequester = fakeToolbarRequester
            localSelectionState.selectAll()
            manager.hasFocus = true
            manager.isInTouchMode = true
            manager.showSelectionToolbar()
        }
        rule.waitForIdle()
        assertThat(fakeToolbarRequester.shown).isTrue()

        // Scroll selected items completely off the top of the viewport.
        val scrollAmount = with(rule.density) { ListHeight.toPx() } * 5f
        rule.runOnIdle { localListState.dispatchRawDelta(scrollAmount) }
        rule.waitForIdle()
        assertThat(fakeToolbarRequester.shown).isFalse()

        // Scroll back to top so the selection re-enters the viewport.
        rule.runOnIdle { localListState.dispatchRawDelta(-scrollAmount) }
        rule.waitForIdle()
        assertThat(fakeToolbarRequester.shown).isTrue()
    }

    /**
     * Grows the selection until it covers at least [count] Texts and returns the number of selected
     * Texts. [SelectionState.selectAll] only selects composed items, but selected items stay
     * pinned, so this alternates scrolling down a page and selecting all again.
     */
    private fun selectAtLeast(count: Int): Int {
        val scrollStep = with(rule.density) { ListHeight.toPx() } * 0.8f
        rule.runOnIdle { selectionState.selectAll() }
        while (rule.runOnIdle { registrar.subselections.size } < count) {
            rule.runOnIdle { listState.dispatchRawDelta(scrollStep) }
            rule.runOnIdle { selectionState.selectAll() }
        }
        return rule.runOnIdle { registrar.subselections.size }
    }

    /**
     * An empty, never-selected [Selectable] that counts how often its coordinates are requested.
     */
    private class CoordinatesCountingSelectable(
        override val selectableId: Long,
        private val coordinates: () -> LayoutCoordinates?,
    ) : Selectable {
        var coordinatesRequests = 0

        override val pinnableContainer: PinnableContainer?
            get() = null

        override val bringIntoViewRequester: BringIntoViewRequester?
            get() = null

        override fun appendSelectableInfoToBuilder(
            builder: SelectionLayoutBuilder,
            isLast: Boolean,
        ) {}

        override fun getSelectAllSelection(): Selection? = null

        override fun getHandlePosition(selection: Selection, isStartHandle: Boolean): Offset =
            Offset.Unspecified

        override fun getLayoutCoordinates(): LayoutCoordinates? {
            coordinatesRequests++
            return coordinates()
        }

        override fun textLayoutResult(): TextLayoutResult? = null

        override fun getText(): AnnotatedString = AnnotatedString("")

        override fun getBoundingBox(offset: Int): Rect = Rect.Zero

        override fun getLineLeft(offset: Int): Float = 0f

        override fun getLineRight(offset: Int): Float = 0f

        override fun getCenterYForOffset(offset: Int): Float = 0f

        override fun getRangeOfLineContaining(offset: Int): TextRange = TextRange.Zero

        override fun getLastVisibleOffset(): Int = 0

        override fun getLineHeight(offset: Int): Float = 0f
    }

    private companion object {
        val ListHeight = 300.dp
        const val SelectedTextCount = 150
        const val ScrollFrames = 6
    }
}
