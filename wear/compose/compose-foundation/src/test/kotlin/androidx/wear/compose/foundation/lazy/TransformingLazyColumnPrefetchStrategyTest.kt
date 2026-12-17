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

@file:Suppress("DEPRECATION") // PrefetchScheduler constructor used to intercept requests in tests.

package androidx.wear.compose.foundation.lazy

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.PrefetchRequest
import androidx.compose.foundation.lazy.layout.PrefetchRequestScope
import androidx.compose.foundation.lazy.layout.PrefetchScheduler
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalFoundationApi::class)
@RunWith(AndroidJUnit4::class)
class TransformingLazyColumnPrefetchStrategyTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun onScroll_forward_schedulesNextAndMarksUrgentIgnoringAfterContentPadding() {
        val fixture = createPrefetchFixture()
        val strategy = TransformingLazyColumnPrefetchStrategy()
        // lastItem reaches bottom at offset(80) + height(30) = 110; viewportHeight = 105 ->
        // distanceToPrefetchItem = 5. Non-zero afterContentPadding must not push the urgency
        // threshold further out.
        val measureResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(visibleItem(index = 0, offset = 0), visibleItem(index = 4, offset = 80)),
                height = 105,
                totalItemsCount = 10,
                afterContentPadding = 50,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = -4f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            // Non-urgent request defers under a budget below the recorded average composition time.
            assertThat(
                    fixture.execute(fixture.requests[0], availableTimeNanos = TIGHT_BUDGET_NANOS)
                )
                .isTrue()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = -10f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            // Once marked urgent, the same request composes index 5 even under the tight budget.
            fixture.executeUntilComposed(
                fixture.requests[0],
                availableTimeNanos = TIGHT_BUDGET_NANOS,
            )
            assertThat(fixture.composedIndices).containsExactly(5)
        }
    }

    @Test
    fun onScroll_backward_schedulesPreviousAndMarksUrgentIgnoringBeforeContentPadding() {
        val fixture = createPrefetchFixture()
        val strategy = TransformingLazyColumnPrefetchStrategy()
        // firstItem offset = -5 -> distanceToPrefetchItem = 5, independent of beforeContentPadding.
        val measureResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(
                        visibleItem(index = 3, offset = -5),
                        visibleItem(index = 6, offset = 85),
                    ),
                height = 105,
                totalItemsCount = 10,
                beforeContentPadding = 50,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = 4f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            assertThat(
                    fixture.execute(fixture.requests[0], availableTimeNanos = TIGHT_BUDGET_NANOS)
                )
                .isTrue()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = 10f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            fixture.executeUntilComposed(
                fixture.requests[0],
                availableTimeNanos = TIGHT_BUDGET_NANOS,
            )
            assertThat(fixture.composedIndices).containsExactly(2)
        }
    }

    @Test
    fun onScroll_reversingDirection_cancelsPreviousHandleAndSchedulesOpposite() {
        val fixture = createPrefetchFixture(warmUpMetrics = false)
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val measureResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(
                        visibleItem(index = 2, offset = -10),
                        visibleItem(index = 5, offset = 90),
                    ),
                height = 120,
                totalItemsCount = 10,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = -2f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            assertThat(fixture.isActive(fixture.requests[0])).isTrue()

            strategy.onScroll(
                delta = 2f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(2)

            // Forward handle was canceled and must not compose even with unlimited time.
            assertThat(fixture.execute(fixture.requests[0], availableTimeNanos = Long.MAX_VALUE))
                .isFalse()
            assertThat(fixture.composedIndices).isEmpty()

            // Opposite handle remains active and composes index 1.
            assertThat(fixture.execute(fixture.requests[1], availableTimeNanos = Long.MAX_VALUE))
                .isFalse()
            assertThat(fixture.composedIndices).containsExactly(1)
        }
    }

    @Test
    fun onVisibleItemsUpdated_clearsAndCancelsPendingHandleWhenPrefetchedItemBecomesVisible() {
        val fixture = createPrefetchFixture(warmUpMetrics = false)
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val initialResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(visibleItem(index = 0, offset = 0), visibleItem(index = 4, offset = 80)),
                height = 100,
                totalItemsCount = 10,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = -2f,
                measureResult = initialResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)

            // While item 5 is still the next expected item, the handle remains active (not
            // canceled).
            strategy.onVisibleItemsUpdated(initialResult)
            assertThat(fixture.isActive(fixture.requests[0])).isTrue()

            // Once item 5 becomes visible, expectedPrefetchIndex shifts to 6, cancelling handle1
            // and clearing the pending prefetch so targeting index 5 again schedules a fresh
            // handle.
            val updatedResult =
                createTestMeasureResult(
                    visibleItems =
                        listOf(
                            visibleItem(index = 1, offset = 0),
                            visibleItem(index = 5, offset = 80),
                        ),
                    height = 100,
                    totalItemsCount = 10,
                )
            strategy.onVisibleItemsUpdated(updatedResult)
            assertThat(fixture.execute(fixture.requests[0], availableTimeNanos = Long.MAX_VALUE))
                .isFalse()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = -2f,
                measureResult = initialResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(2)
            assertThat(fixture.execute(fixture.requests[1], availableTimeNanos = Long.MAX_VALUE))
                .isFalse()
            assertThat(fixture.composedIndices).containsExactly(5)
        }
    }

    @Test
    fun onVisibleItemsUpdated_backward_clearsAndCancelsPendingHandleWhenPrefetchedItemBecomesVisible() {
        val fixture = createPrefetchFixture(warmUpMetrics = false)
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val initialResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(visibleItem(index = 4, offset = 0), visibleItem(index = 8, offset = 80)),
                height = 100,
                totalItemsCount = 10,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = 2f,
                measureResult = initialResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)

            // While item 3 is still the previous expected item, the handle remains active.
            strategy.onVisibleItemsUpdated(initialResult)
            assertThat(fixture.isActive(fixture.requests[0])).isTrue()

            // Once item 3 becomes visible, expectedPrefetchIndex shifts to 2, cancelling handle1
            // and clearing the pending prefetch so targeting index 3 again schedules a fresh
            // handle.
            val updatedResult =
                createTestMeasureResult(
                    visibleItems =
                        listOf(
                            visibleItem(index = 3, offset = 0),
                            visibleItem(index = 7, offset = 80),
                        ),
                    height = 100,
                    totalItemsCount = 10,
                )
            strategy.onVisibleItemsUpdated(updatedResult)
            assertThat(fixture.execute(fixture.requests[0], availableTimeNanos = Long.MAX_VALUE))
                .isFalse()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = 2f,
                measureResult = initialResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(2)
            assertThat(fixture.execute(fixture.requests[1], availableTimeNanos = Long.MAX_VALUE))
                .isFalse()
            assertThat(fixture.composedIndices).containsExactly(3)
        }
    }

    @Test
    fun onScroll_forwardWithItemSpacing_includesSpacingInUrgencyDistance() {
        val fixture = createPrefetchFixture()
        val strategy = TransformingLazyColumnPrefetchStrategy()
        // lastItem reaches bottom at offset(70) + height(30) + itemSpacing(12) = 112;
        // viewportHeight = 105 -> distanceToPrefetchItem = 7 (without itemSpacing it would be -5).
        val measureResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(visibleItem(index = 0, offset = 0), visibleItem(index = 4, offset = 70)),
                height = 105,
                totalItemsCount = 10,
                itemSpacing = 12,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = -6f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            assertThat(
                    fixture.execute(fixture.requests[0], availableTimeNanos = TIGHT_BUDGET_NANOS)
                )
                .isTrue()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = -8f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            fixture.executeUntilComposed(
                fixture.requests[0],
                availableTimeNanos = TIGHT_BUDGET_NANOS,
            )
            assertThat(fixture.composedIndices).containsExactly(5)
        }
    }

    @Test
    fun onScroll_reverseLayout_schedulesSameLogicalIndexAndUrgency() {
        val fixture = createPrefetchFixture()
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val measureResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(
                        visibleItem(index = 0, offset = 0, reverseLayout = true),
                        visibleItem(index = 4, offset = 80, reverseLayout = true),
                    ),
                height = 105,
                totalItemsCount = 10,
                reverseLayout = true,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = -4f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            assertThat(
                    fixture.execute(fixture.requests[0], availableTimeNanos = TIGHT_BUDGET_NANOS)
                )
                .isTrue()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = -10f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            fixture.executeUntilComposed(
                fixture.requests[0],
                availableTimeNanos = TIGHT_BUDGET_NANOS,
            )
            assertThat(fixture.composedIndices).containsExactly(5)
        }
    }

    @Test
    fun onScroll_reverseLayout_backward_schedulesPreviousAndMarksUrgent() {
        val fixture = createPrefetchFixture()
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val measureResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(
                        visibleItem(index = 3, offset = -5, reverseLayout = true),
                        visibleItem(index = 6, offset = 85, reverseLayout = true),
                    ),
                height = 105,
                totalItemsCount = 10,
                reverseLayout = true,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = 4f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            assertThat(
                    fixture.execute(fixture.requests[0], availableTimeNanos = TIGHT_BUDGET_NANOS)
                )
                .isTrue()
            assertThat(fixture.composedIndices).isEmpty()

            strategy.onScroll(
                delta = 10f,
                measureResult = measureResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            fixture.executeUntilComposed(
                fixture.requests[0],
                availableTimeNanos = TIGHT_BUDGET_NANOS,
            )
            assertThat(fixture.composedIndices).containsExactly(2)
        }
    }

    @Test
    fun onScroll_outOfBoundsAndEmptyVisibleItems_doesNotSchedule() {
        val fixture = createPrefetchFixture(warmUpMetrics = false)
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val boundaryResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(
                        visibleItem(index = 0, offset = -10),
                        visibleItem(index = 3, offset = 80),
                    ),
                height = 100,
                totalItemsCount = 4,
            )
        val emptyResult =
            createTestMeasureResult(
                visibleItems = emptyList(),
                height = 100,
                totalItemsCount = 4,
            )

        // Out-of-bounds targets (index -1 or totalItemsCount) and empty lists must not schedule.
        rule.runOnIdle {
            strategy.onScroll(
                delta = -2f,
                measureResult = boundaryResult,
                prefetchState = fixture.prefetchState,
            )
            strategy.onScroll(
                delta = 2f,
                measureResult = boundaryResult,
                prefetchState = fixture.prefetchState,
            )
            strategy.onScroll(
                delta = -2f,
                measureResult = emptyResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).isEmpty()
        }
    }

    @Test
    fun onVisibleItemsUpdated_emptyVisibleItems_doesNotCrashOrSchedule() {
        val fixture = createPrefetchFixture(warmUpMetrics = false)
        val strategy = TransformingLazyColumnPrefetchStrategy()
        val midResult =
            createTestMeasureResult(
                visibleItems =
                    listOf(visibleItem(index = 0, offset = 0), visibleItem(index = 2, offset = 80)),
                height = 100,
                totalItemsCount = 4,
            )
        val emptyResult =
            createTestMeasureResult(
                visibleItems = emptyList(),
                height = 100,
                totalItemsCount = 4,
            )

        rule.runOnIdle {
            strategy.onScroll(
                delta = -2f,
                measureResult = midResult,
                prefetchState = fixture.prefetchState,
            )
            assertThat(fixture.requests).hasSize(1)
            strategy.onVisibleItemsUpdated(emptyResult)

            assertThat(fixture.requests).hasSize(1)
        }
    }

    private fun createPrefetchFixture(
        itemCount: Int = 10,
        warmUpMetrics: Boolean = true,
    ): PrefetchFixture {
        val warmupIndex = itemCount
        val requests = mutableListOf<PrefetchRequest>()
        val composedIndices = mutableListOf<Int>()
        val scheduler =
            object : PrefetchScheduler {
                override fun schedulePrefetch(prefetchRequest: PrefetchRequest) {
                    requests.add(prefetchRequest)
                }
            }
        val prefetchState = LazyLayoutPrefetchState(prefetchScheduler = scheduler)

        val itemProvider =
            object : LazyLayoutItemProvider {
                override val itemCount: Int = itemCount + 1

                @Composable
                override fun Item(index: Int, key: Any) {
                    if (index == warmupIndex) {
                        // Ensure recorded composition timing (even after EWMA 1/4 weighting)
                        // stays well above TIGHT_BUDGET_NANOS so non-urgent requests
                        // deterministically defer under TIGHT_BUDGET_NANOS.
                        val deadline = System.nanoTime() + WARMUP_SPIN_NANOS
                        while (System.nanoTime() < deadline) {
                            // busy wait to seed PrefetchMetrics average
                        }
                    } else {
                        composedIndices.add(index)
                        Box {}
                    }
                }
            }

        rule.setContent {
            LazyLayout(itemProvider = { itemProvider }, prefetchState = prefetchState) { _ ->
                layout(0, 0) {}
            }
        }

        val fixture = PrefetchFixture(prefetchState, requests, composedIndices)

        if (warmUpMetrics) {
            // Warm up PrefetchMetrics with one item so non-urgent requests have an average
            // composition time above TIGHT_BUDGET_NANOS and defer under it while urgent requests
            // still execute.
            rule.runOnIdle {
                val handle =
                    prefetchState.schedulePrecompositionAndPremeasure(warmupIndex, Constraints())
                assertThat(requests).hasSize(1)
                val warmupRequest = requests.removeAt(0)
                assertThat(fixture.execute(warmupRequest, availableTimeNanos = Long.MAX_VALUE))
                    .isFalse()
                handle.cancel()
                composedIndices.clear()
            }
        }

        return fixture
    }

    private class PrefetchFixture(
        val prefetchState: LazyLayoutPrefetchState,
        val requests: MutableList<PrefetchRequest>,
        val composedIndices: MutableList<Int>,
    ) {
        /**
         * Probes whether [request] is still active (not canceled) without composing it: a 0ns
         * budget always defers active requests (even urgent ones) and returns `true`, whereas a
         * canceled request exits immediately with `false`.
         */
        fun isActive(request: PrefetchRequest): Boolean = execute(request, availableTimeNanos = 0L)

        fun execute(request: PrefetchRequest, availableTimeNanos: Long): Boolean {
            val scope =
                object : PrefetchRequestScope {
                    override fun availableTimeNanos(): Long = availableTimeNanos
                }
            return with(request) { scope.execute() }
        }

        fun executeUntilComposed(request: PrefetchRequest, availableTimeNanos: Long) {
            val initialCount = composedIndices.size
            repeat(5) {
                if (composedIndices.size > initialCount) return
                if (!execute(request, availableTimeNanos)) return
            }
        }
    }

    private companion object {
        const val WARMUP_SPIN_NANOS = 40_000_000L
        const val TIGHT_BUDGET_NANOS = 2_000_000L
    }

    private fun visibleItem(
        index: Int,
        offset: Int,
        height: Int = 30,
        reverseLayout: Boolean = false,
    ): TransformingLazyColumnVisibleItemInfo =
        TransformingLazyColumnMeasuredItem(
                index = index,
                placeable = EmptyPlaceable(width = 100, height = height),
                containerConstraints = Constraints(),
                offset = offset,
                spacing = 0,
                leftPadding = 0,
                rightPadding = 0,
                measureScrollProgress = TransformingLazyColumnItemScrollProgress(0.2f, 0.5f),
                measurementDirection = MeasurementDirection.DOWNWARD,
                horizontalAlignment = Alignment.CenterHorizontally,
                layoutDirection = LayoutDirection.Ltr,
                reverseLayout = reverseLayout,
                key = index,
                contentType = null,
            )
            .apply { markMeasured() }
}
