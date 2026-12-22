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

package androidx.wear.compose.material3.lazy

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.MediumTest
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnFirstLayoutItemProvider
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnVisibleItemInfo
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(TestParameterInjector::class)
public class TransformingLazyColumnFirstLayoutItemProviderTest {

    @get:Rule val rule = createComposeRule()

    private val itemsCount = 10
    private lateinit var state: TransformingLazyColumnState
    private lateinit var provider: TransformingLazyColumnFirstLayoutItemProvider

    private val targetIndex = 5

    @Test
    fun firstVisibleItemLayoutItemInfo_returnsFirstVisibleItem() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                if (state.isScrollInProgress) null else state.firstVisibleItemLayoutItemInfo
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp),
                state = state,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) { state.scrollToItem(targetIndex) }
        }

        rule.runOnIdle {
            val firstVisibleItem = state.layoutInfo.visibleItems.first()
            val firstLayoutItem = provider.getFirstLayoutItem()
            assertThat(firstLayoutItem).isNotNull()
            assertThat(firstLayoutItem!!.index).isEqualTo(firstVisibleItem.index)
            assertThat(firstLayoutItem.key).isNull()
            assertThat(firstLayoutItem.offset).isEqualTo(firstVisibleItem.offset)
            assertThat(firstLayoutItem.itemEdge)
                .isEqualTo(TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start)
        }
    }

    @Test
    fun firstVisibleItemLayoutItemInfo_emptyVisibleItems_returnsCenterItem() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                if (state.isScrollInProgress) null else state.firstVisibleItemLayoutItemInfo
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp),
                state = state,
                firstLayoutItemProvider = provider,
            ) {
                items(0) {}
            }
        }

        rule.runOnIdle {
            val firstLayoutItem = provider.getFirstLayoutItem()
            assertThat(firstLayoutItem).isNotNull()
            assertThat(firstLayoutItem.key).isEqualTo("key5")
        }
    }

    @Test
    fun firstVisibleItemLayoutItemInfo_scrollInProgress_returnsCenterItem() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                if (state.isScrollInProgress) null else state.firstVisibleItemLayoutItemInfo
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp),
                state = state,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        var firstLayoutItem: TransformingLazyColumnFirstLayoutItemProvider.ItemInfo? = null
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) {
                state.scrollToItem(targetIndex)
                state.scroll(MutatePriority.UserInput) {
                    Snapshot.sendApplyNotifications()
                    firstLayoutItem = provider.getFirstLayoutItem()
                }
            }
        }

        rule.runOnIdle {
            assertThat(firstLayoutItem).isNotNull()
            assertThat(firstLayoutItem!!.key).isEqualTo("key5")
        }
    }

    @Test
    fun firstVisibleItemLayoutItemInfo_itemBelowFirstVisibleRemoved_keepsFirstVisibleItem() {
        val itemsList =
            mutableStateListOf<String>().apply { addAll((0 until itemsCount).map { "key$it" }) }
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                if (state.isScrollInProgress) null else state.firstVisibleItemLayoutItemInfo
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp),
                state = state,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsList, key = { it }) { key -> Spacer(Modifier.height(100.dp)) }
            }
        }

        // Scroll to item 5 (visible items [4, 5, 6], first is 4), verify initial item,
        // and remove item 5 below it
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) { state.scrollToItem(5) }
        }
        lateinit var firstVisibleBefore: TransformingLazyColumnVisibleItemInfo
        lateinit var firstVisibleAfter: TransformingLazyColumnVisibleItemInfo
        rule.runOnIdle {
            firstVisibleBefore = state.layoutInfo.visibleItems.first()
            assertThat(firstVisibleBefore.index).isEqualTo(4)
            assertThat(firstVisibleBefore.key).isEqualTo("key4")

            // Remove item 5 (which is below first visible item 4)
            itemsList.removeAt(5)
        }

        // Verify first visible item remains "key4" at index 4 with the same offset
        rule.runOnIdle {
            firstVisibleAfter = state.layoutInfo.visibleItems.first()
            // The first visible item should still be "key4", but now item 5 (index 5) is removed,
            // so the next item in the list is "key6", which shifts to index 5.
            // But "key4" itself should not have shifted index! It should still be index 4.
            // And it should have the same offset.
            assertThat(firstVisibleAfter.key).isEqualTo("key4")
            assertThat(firstVisibleAfter.index).isEqualTo(4)
            assertThat(firstVisibleAfter.offset).isEqualTo(firstVisibleBefore.offset)
        }
    }

    @Test
    fun firstVisibleItemLayoutItemInfo_firstVisibleItemRemoved_keepsSameOffsetForNextItem() {
        val itemsList =
            mutableStateListOf<String>().apply { addAll((0 until itemsCount).map { "key$it" }) }
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                if (state.isScrollInProgress) null else state.firstVisibleItemLayoutItemInfo
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp),
                state = state,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsList, key = { it }) { key -> Spacer(Modifier.height(100.dp)) }
            }
        }

        // Scroll to item 5 (visible items [4, 5, 6], first is 4), verify initial item,
        // and remove it
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) { state.scrollToItem(5) }
        }
        lateinit var firstVisibleBefore: TransformingLazyColumnVisibleItemInfo
        lateinit var firstVisibleAfter: TransformingLazyColumnVisibleItemInfo
        rule.runOnIdle {
            firstVisibleBefore = state.layoutInfo.visibleItems.first()
            assertThat(firstVisibleBefore.index).isEqualTo(4)
            assertThat(firstVisibleBefore.key).isEqualTo("key4")

            // Remove the first visible item ("key4", which is at index 4)
            itemsList.removeAt(4)
        }

        // Verify next item ("key5") becomes first visible at index 4 with the same offset
        rule.runOnIdle {
            firstVisibleAfter = state.layoutInfo.visibleItems.first()
            // The old "key4" was removed.
            // The item that was at index 5 ("key5") should now be at index 4.
            // It should become the new first visible item.
            // And it should have the same top offset as the old first visible item ("key4") had.
            assertThat(firstVisibleAfter.key).isEqualTo("key5")
            assertThat(firstVisibleAfter.index).isEqualTo(4)
            assertThat(firstVisibleAfter.offset).isEqualTo(firstVisibleBefore.offset)
        }
    }

    @Test
    fun layoutItemInfoOf_alignsToItemStartEdge() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                state.layoutItemInfoOf(
                    itemKey = "key2",
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                )
            }
            TransformingLazyColumn(modifier = Modifier.height(300.dp), state = state) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        rule.runOnIdle {
            val resolved = provider.getFirstLayoutItem()
            assertThat(resolved).isNotNull()
            assertThat(resolved!!.index).isEqualTo(2)
            assertThat(resolved.key).isEqualTo("key2")
            assertThat(resolved.itemEdge)
                .isEqualTo(TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start)
        }
    }

    @Test
    fun layoutItemInfoOf_alignsToItemEndEdge() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                state.layoutItemInfoOf(
                    itemKey = "key2",
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                )
            }
            TransformingLazyColumn(modifier = Modifier.height(300.dp), state = state) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        rule.runOnIdle {
            val resolved = provider.getFirstLayoutItem()
            assertThat(resolved).isNotNull()
            assertThat(resolved!!.index).isEqualTo(2)
            assertThat(resolved.key).isEqualTo("key2")
            assertThat(resolved.itemEdge)
                .isEqualTo(TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End)
        }
    }

    @Test
    fun layoutItemInfoOf_keyNotFound_returnsCenterItem() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                state.layoutItemInfoOf(
                    itemKey = "nonexistent",
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                )
            }
            TransformingLazyColumn(modifier = Modifier.height(300.dp), state = state) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        rule.runOnIdle {
            val resolved = provider.getFirstLayoutItem()
            assertThat(resolved).isNotNull()
            assertThat(resolved.key).isEqualTo("key5")
        }
    }

    @Test
    fun layoutItemInfoOf_scrollInProgress_resolvesItem() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                state.layoutItemInfoOf(
                    itemKey = "key2",
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                )
            }
            TransformingLazyColumn(modifier = Modifier.height(300.dp), state = state) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        var resolved: TransformingLazyColumnFirstLayoutItemProvider.ItemInfo? = null
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) {
                state.scroll(MutatePriority.UserInput) {
                    Snapshot.sendApplyNotifications()
                    resolved = provider.getFirstLayoutItem()
                }
            }
        }

        val finalResolved = resolved
        assertThat(finalResolved).isNotNull()
        assertThat(finalResolved!!.index).isEqualTo(2)
        assertThat(finalResolved.key).isEqualTo("key2")
    }

    @Test
    fun firstVisibleItemLayoutItemInfo_reverseLayout_preservesOffsetOnDeletion() {
        val itemsList =
            mutableStateListOf<String>().apply { addAll((0 until itemsCount).map { "key$it" }) }
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                if (state.isScrollInProgress) null else state.firstVisibleItemLayoutItemInfo
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp).testTag("tlc"),
                state = state,
                reverseLayout = true,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsList, key = { it }) { key ->
                    Spacer(Modifier.height(100.dp).testTag(key))
                }
            }
        }

        // Scroll to item 5 and verify initial reverse-layout first visible item and bounds
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) { state.scrollToItem(5) }
        }
        lateinit var firstVisibleBefore: TransformingLazyColumnVisibleItemInfo
        rule.runOnIdle {
            firstVisibleBefore = state.layoutInfo.visibleItems.first()
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(firstVisibleBefore.index).isEqualTo(4)
            assertThat(firstVisibleBefore.key).isEqualTo("key4")
        }
        val tolerance = 1.dp
        val listBounds = rule.onNodeWithTag("tlc").getUnclippedBoundsInRoot()
        val key4BoundsBefore = rule.onNodeWithTag("key4").getUnclippedBoundsInRoot()
        val key5BoundsBefore = rule.onNodeWithTag("key5").getUnclippedBoundsInRoot()
        assertThat(key4BoundsBefore.top).isGreaterThan(key5BoundsBefore.top)
        assertThat(with(rule.density) { (listBounds.bottom - key4BoundsBefore.bottom).toPx() })
            .isWithin(with(rule.density) { tolerance.toPx() })
            .of(firstVisibleBefore.offset.toFloat())

        // Remove "key5", the scroll anchor centered by scrollToItem(5); verify "key4"
        // stays anchored at the same offset and visual bottom edge
        rule.runOnIdle { itemsList.removeAt(5) }
        rule.runOnIdle {
            val afterOtherDelete = state.layoutInfo.visibleItems.first()
            assertThat(afterOtherDelete.key).isEqualTo("key4")
            assertThat(afterOtherDelete.index).isEqualTo(4)
            assertThat(afterOtherDelete.offset).isEqualTo(firstVisibleBefore.offset)
        }
        val key4BoundsAfterOtherDelete = rule.onNodeWithTag("key4").getUnclippedBoundsInRoot()
        assertThat(key4BoundsAfterOtherDelete.bottom - key4BoundsBefore.bottom)
            .isAtLeast(-tolerance)
        assertThat(key4BoundsAfterOtherDelete.bottom - key4BoundsBefore.bottom).isAtMost(tolerance)

        // Delete "key4" itself; verify replacement item ("key6", since "key5" was already
        // deleted) moves to index 4 and keeps "key4"'s offset and visual bottom edge
        rule.runOnIdle { itemsList.removeAt(4) }
        rule.runOnIdle {
            val afterAnchorDelete = state.layoutInfo.visibleItems.first()
            assertThat(afterAnchorDelete.key).isEqualTo("key6")
            assertThat(afterAnchorDelete.index).isEqualTo(4)
            assertThat(afterAnchorDelete.offset).isEqualTo(firstVisibleBefore.offset)
        }
        val key6BoundsAfterAnchorDelete = rule.onNodeWithTag("key6").getUnclippedBoundsInRoot()
        assertThat(key6BoundsAfterAnchorDelete.bottom - key4BoundsBefore.bottom)
            .isAtLeast(-tolerance)
        assertThat(key6BoundsAfterAnchorDelete.bottom - key4BoundsBefore.bottom).isAtMost(tolerance)
    }

    @Test
    fun layoutItemInfoOf_reverseLayout_itemEdgeStart_anchorsCorrectly() {
        var key5Height by mutableStateOf(100.dp)
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                state.layoutItemInfoOf(
                    itemKey = "key6",
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                )
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp).testTag("tlc"),
                state = state,
                reverseLayout = true,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsCount, key = { "key$it" }) { index ->
                    val heightDp = if (index == 5) key5Height else 100.dp
                    Spacer(Modifier.height(heightDp).testTag("key$index"))
                }
            }
        }

        // Scroll to item 5 and verify initial "key6" Start-edge anchor offset
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) { state.scrollToItem(5) }
        }
        val fallbackSentinel =
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 0,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = -1,
                key = "fallback",
            )
        var initialKey5Offset = 0
        var initialKey6Offset = 0
        rule.runOnIdle {
            val item5 = state.layoutInfo.visibleItems.first { it.key == "key5" }
            val item6 = state.layoutInfo.visibleItems.first { it.key == "key6" }
            initialKey5Offset = item5.offset
            initialKey6Offset = item6.offset
            val resolved = provider.getFirstLayoutItem(fallbackSentinel)
            assertThat(resolved.index).isEqualTo(6)
            assertThat(resolved.key).isEqualTo("key6")
            assertThat(resolved.itemEdge)
                .isEqualTo(TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start)
            assertThat(resolved.offset).isEqualTo(initialKey6Offset)
        }
        val tolerance = 1.dp
        val key6BoundsBefore = rule.onNodeWithTag("key6").getUnclippedBoundsInRoot()

        // Expand "key5" and verify "key6" stays anchored at ItemEdge.Start (visual bottom
        // under reverseLayout) while "key5" grows toward lower indices (expanding the default
        // center anchor would push "key6" without firstLayoutItemProvider)
        rule.runOnIdle { key5Height = 150.dp }
        rule.runOnIdle {
            val item5After = state.layoutInfo.visibleItems.first { it.key == "key5" }
            val item6After = state.layoutInfo.visibleItems.first { it.key == "key6" }
            assertThat(item6After.offset).isEqualTo(initialKey6Offset)
            assertThat(item5After.offset).isLessThan(initialKey5Offset)
        }
        val key6BoundsAfter = rule.onNodeWithTag("key6").getUnclippedBoundsInRoot()
        assertThat(key6BoundsAfter.bottom - key6BoundsBefore.bottom).isAtLeast(-tolerance)
        assertThat(key6BoundsAfter.bottom - key6BoundsBefore.bottom).isAtMost(tolerance)
    }

    @Test
    fun layoutItemInfoOf_reverseLayout_itemEdgeEnd_anchorsCorrectly() {
        var key5Height by mutableStateOf(100.dp)
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            provider = rememberTransformingLazyColumnFirstLayoutItemProvider {
                state.layoutItemInfoOf(
                    itemKey = "key5",
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                )
            }
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp).testTag("tlc"),
                state = state,
                reverseLayout = true,
                firstLayoutItemProvider = provider,
            ) {
                items(itemsCount, key = { "key$it" }) { index ->
                    val heightDp = if (index == 5) key5Height else 100.dp
                    Spacer(Modifier.height(heightDp).testTag("key$index"))
                }
            }
        }

        // Scroll to item 5 and verify initial "key5" End-edge anchor offset
        runBlocking {
            withContext(Dispatchers.Main + AutoTestFrameClock()) { state.scrollToItem(5) }
        }
        val fallbackSentinel =
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 0,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = -1,
                key = "fallback",
            )
        var initialKey5Offset = 0
        var initialKey5Height = 0
        var initialKey5EndOffset = 0
        rule.runOnIdle {
            val item5 = state.layoutInfo.visibleItems.first { it.key == "key5" }
            initialKey5Offset = item5.offset
            initialKey5Height = item5.transformedHeight
            initialKey5EndOffset = item5.offset + item5.transformedHeight
            val resolved = provider.getFirstLayoutItem(fallbackSentinel)
            assertThat(resolved.index).isEqualTo(5)
            assertThat(resolved.key).isEqualTo("key5")
            assertThat(resolved.itemEdge)
                .isEqualTo(TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End)
            assertThat(resolved.offset).isEqualTo(initialKey5EndOffset)
        }
        val tolerance = 1.dp
        val key5BoundsBefore = rule.onNodeWithTag("key5").getUnclippedBoundsInRoot()

        // Expand "key5" and verify its End edge (visual top under reverseLayout) stays
        // anchored while its Start edge (visual bottom) grows downward
        rule.runOnIdle { key5Height = 150.dp }
        rule.runOnIdle {
            val item5After = state.layoutInfo.visibleItems.first { it.key == "key5" }
            assertThat(item5After.transformedHeight).isGreaterThan(initialKey5Height)
            assertThat(item5After.offset).isLessThan(initialKey5Offset)
            assertThat(item5After.offset + item5After.transformedHeight)
                .isEqualTo(initialKey5EndOffset)
        }
        val key5BoundsAfter = rule.onNodeWithTag("key5").getUnclippedBoundsInRoot()
        assertThat(key5BoundsAfter.top - key5BoundsBefore.top).isAtLeast(-tolerance)
        assertThat(key5BoundsAfter.top - key5BoundsBefore.top).isAtMost(tolerance)
        assertThat(key5BoundsAfter.bottom).isGreaterThan(key5BoundsBefore.bottom)
    }

    @Test
    fun layoutItemInfoOf_returnsNullWhenKeyNotVisible(@TestParameter reverseLayout: Boolean) {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            TransformingLazyColumn(
                modifier = Modifier.height(300.dp),
                state = state,
                reverseLayout = reverseLayout,
            ) {
                items(itemsCount, key = { "key$it" }) { Spacer(Modifier.height(100.dp)) }
            }
        }

        rule.runOnIdle {
            assertThat(
                    state.layoutItemInfoOf(
                        itemKey = "key${itemsCount - 1}",
                        itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                    )
                )
                .isNull()
            assertThat(
                    state.layoutItemInfoOf(
                        itemKey = "key0",
                        itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                    )
                )
                .isNotNull()
        }
    }

    private class AutoTestFrameClock : MonotonicFrameClock {
        private val time = AtomicLong(0)

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            return onFrame(time.getAndAdd(16_000_000))
        }
    }

    private fun TransformingLazyColumnFirstLayoutItemProvider.getFirstLayoutItem(
        centerItem: TransformingLazyColumnFirstLayoutItemProvider.ItemInfo? = null
    ): TransformingLazyColumnFirstLayoutItemProvider.ItemInfo {
        val resolvedCenterItem =
            centerItem
                ?: TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                    index = 5,
                    itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                    offset = 100,
                    key = "key5",
                )
        return getFirstLayoutItem(resolvedCenterItem)
    }
}
