/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.ui.input.pointer.util

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.indirect.IndirectPointerInputChange
import androidx.compose.ui.input.pointer.HistoricalChange
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Velocity
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Tests that the [FrameworkVelocityTracker] works as expected, without depending on the underlying
 * implementation of the Framework VelocityTracker.
 */
@SmallTest
@RunWith(JUnit4::class)
class FrameworkVelocityTrackerTest {

    private val MaximumVelocity = Velocity(Float.MAX_VALUE, Float.MAX_VALUE)

    private fun addStroke(tracker: FrameworkVelocityTracker) {
        // Movement at 1000 units/second, for 10 steps.
        val timeStep = 10L
        val stepCount = 10
        // X will have positive velocity; Y will have negative velocity.
        val xStep = 10f
        val yStep = -10f
        for (i in 1..stepCount) {
            tracker.addPosition(i * timeStep, Offset(i * xStep, i * yStep))
        }
    }

    @Test
    fun addPosition_generatesVelocity() {
        val tracker = FrameworkVelocityTracker()
        addStroke(tracker)

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isGreaterThan(0f)
        assertThat(velocity.y).isLessThan(0f)
    }

    @Test
    fun addPointerInputChange_generatesVelocity() {
        val tracker = FrameworkVelocityTracker()
        // Movement at 1000 units/second.
        val timeStep = 10L
        val stepCount = 10
        // X will have positive velocity; Y will have negative velocity.
        val xStep = 10f
        val yStep = -10f

        tracker.addPointerInputChange(createDownEvent(0, Offset.Zero), Offset.Zero)
        for (i in 1..stepCount) {
            tracker.addPointerInputChange(
                createMoveEvent(i * timeStep, Offset(i * xStep, i * yStep)),
                Offset.Zero,
            )
        }
        tracker.addPointerInputChange(createUpEvent(stepCount * timeStep), Offset.Zero)

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isGreaterThan(0f)
        assertThat(velocity.y).isLessThan(0f)

        // A down event is a reset.
        tracker.addPointerInputChange(
            createDownEvent((stepCount + 1) * timeStep, Offset.Zero),
            Offset.Zero,
        )
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)
    }

    @Test
    fun addPointerInputChangeWithHistory_generatesVelocity() {
        // This test is identical to addPointerInputChange_generatesVelocity, except that all of
        // the move events are sent as a single PointerInputChange with historical events.

        val tracker = FrameworkVelocityTracker()
        // Movement at 1000 units/second.
        val timeStep = 10L
        val stepCount = 10
        // X will have positive velocity; Y will have negative velocity.
        val xStep = 10f
        val yStep = -10f

        tracker.addPointerInputChange(createDownEvent(0, Offset.Zero), Offset.Zero)

        val history = mutableListOf<HistoricalChange>()
        for (i in 1..stepCount - 1) {
            history.add(HistoricalChange(i * timeStep, Offset(i * xStep, i * yStep)))
        }
        tracker.addPointerInputChange(
            createMoveEvent(
                stepCount * timeStep,
                Offset(stepCount * xStep, stepCount * yStep),
                history,
            ),
            Offset.Zero,
        )

        tracker.addPointerInputChange(createUpEvent(stepCount * timeStep), Offset.Zero)

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isGreaterThan(0f)
        assertThat(velocity.y).isLessThan(0f)

        // A down event is a reset.
        tracker.addPointerInputChange(
            createDownEvent((stepCount + 1) * timeStep, Offset.Zero),
            Offset.Zero,
        )
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)
    }

    @Test
    fun longBatches_producePositiveVelocity() {
        val tracker = FrameworkVelocityTracker()
        val timeStep = 10L
        val xStep = 10f

        tracker.addPointerInputChange(createDownEvent(0L, Offset.Zero), Offset.Zero)
        tracker.addPointerInputChange(
            createMoveEvent(timeStep, Offset(xStep, 0f)),
            Offset.Zero,
        )

        // Batch spanning 60ms: total duration >40ms, but each consecutive step is 10ms.
        val history = mutableListOf<HistoricalChange>()
        for (i in 2..6) {
            history.add(HistoricalChange(i * timeStep, Offset(i * xStep, 0f)))
        }
        tracker.addPointerInputChange(
            createMoveEvent(7 * timeStep, Offset(7 * xStep, 0f), history),
            Offset.Zero,
        )

        // The long batch should not have reset the velocity tracker.
        val velocity = tracker.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isGreaterThan(0f)
    }

    @Test
    fun duplicateEventTimes_stationaryPointer_calculatesZeroVelocity() {
        val tracker = FrameworkVelocityTracker()

        val offset = Offset(1000f, 1000f)
        tracker.addPointerInputChange(createDownEvent(0L, Offset.Zero), offset)

        // Add an event with no movement that contains a historical event with the same timestamp
        // as the last event.
        val history = listOf(HistoricalChange(0L, Offset.Zero))
        tracker.addPointerInputChange(createMoveEvent(8L, Offset.Zero, history), offset)

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        assertThat(velocity).isEqualTo(Velocity.Zero)
    }

    @Test
    fun calculateVelocity_maximumApplied() {
        val tracker = FrameworkVelocityTracker()
        addStroke(tracker)

        val velocityLimit = Velocity(5f, 5f)
        val velocity = tracker.calculateVelocity(velocityLimit)
        assertThat(velocity.x).isAtMost(velocityLimit.x)
        assertThat(velocity.y).isAtLeast(-velocityLimit.y)
    }

    @Test
    fun resetTracking_worksAsExpected() {
        val tracker = FrameworkVelocityTracker()
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)

        addStroke(tracker)
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isNotEqualTo(Velocity.Zero)

        tracker.resetTracking()
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)

        addStroke(tracker)
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isNotEqualTo(Velocity.Zero)
    }

    @Test
    fun longGapBetweenEvents_resetsTracking() {
        val tracker = FrameworkVelocityTracker()
        addStroke(tracker)
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isNotEqualTo(Velocity.Zero)

        tracker.addPosition(1000L, Offset(1000f, 1000f))
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)
    }

    @Test
    fun addIndirectPointerInputChange_generatesVelocityAndResetsOnDown() {
        val tracker = FrameworkVelocityTracker()
        val timeStep = 10L
        val stepCount = 10
        val xStep = 10f
        val yStep = -10f

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 0L,
                position = Offset.Zero,
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset.Zero,
                previousPressed = false,
            )
        )
        for (i in 1..stepCount) {
            tracker.addIndirectPointerInputChange(
                IndirectPointerInputChange(
                    id = PointerId(0L),
                    uptimeMillis = i * timeStep,
                    position = Offset(i * xStep, i * yStep),
                    pressed = true,
                    pressure = 1.0f,
                    previousUptimeMillis = (i - 1) * timeStep,
                    previousPosition = Offset((i - 1) * xStep, (i - 1) * yStep),
                    previousPressed = true,
                )
            )
        }
        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = stepCount * timeStep,
                position = Offset(stepCount * xStep, stepCount * yStep),
                pressed = false,
                pressure = 0.0f,
                previousUptimeMillis = stepCount * timeStep,
                previousPosition = Offset(stepCount * xStep, stepCount * yStep),
                previousPressed = true,
            )
        )

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isGreaterThan(0f)
        assertThat(velocity.y).isLessThan(0f)

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = (stepCount + 1) * timeStep,
                position = Offset.Zero,
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = stepCount * timeStep,
                previousPosition = Offset(stepCount * xStep, stepCount * yStep),
                previousPressed = false,
            )
        )
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)
    }

    @Test
    fun addIndirectPointerInputChange_withHistory_matchesAddPositionAndResetsOnDown() {
        val tracker = FrameworkVelocityTracker()
        val reference = FrameworkVelocityTracker()
        val timeStep = 10L
        val stepCount = 10
        val start = Offset(1000f, 1000f)

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 0L,
                position = start,
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = start,
                previousPressed = false,
            )
        )
        reference.addPosition(0L, start)

        val history = mutableListOf<HistoricalChange>()
        for (i in 1 until stepCount) {
            val pos = Offset(start.x - (i * i * 10f), start.y - (i * i * 5f))
            history.add(HistoricalChange(i * timeStep, pos))
            reference.addPosition(i * timeStep, pos)
        }
        val finalPos =
            Offset(start.x - (stepCount * stepCount * 10f), start.y - (stepCount * stepCount * 5f))
        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = stepCount * timeStep,
                position = finalPos,
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = start,
                previousPressed = true,
                historical = history,
            )
        )
        reference.addPosition(stepCount * timeStep, finalPos)

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = (stepCount + 1) * timeStep,
                position = finalPos,
                pressed = false,
                pressure = 0.0f,
                previousUptimeMillis = stepCount * timeStep,
                previousPosition = finalPos,
                previousPressed = true,
            )
        )

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        val expected = reference.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isLessThan(0f)
        assertThat(velocity.y).isLessThan(0f)
        assertThat(velocity.x).isWithin(0.1f).of(expected.x)
        assertThat(velocity.y).isWithin(0.1f).of(expected.y)

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = (stepCount + 2) * timeStep,
                position = start,
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = (stepCount + 1) * timeStep,
                previousPosition = finalPos,
                previousPressed = false,
            )
        )
        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)
    }

    @Test
    fun addIndirectPointerInputChange_singleHistoricalEvent_matchesAddPosition() {
        val tracker = FrameworkVelocityTracker()
        val reference = FrameworkVelocityTracker()

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 0L,
                position = Offset(1000f, 500f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset(1000f, 500f),
                previousPressed = false,
            )
        )
        reference.addPosition(0L, Offset(1000f, 500f))

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 20L,
                position = Offset(800f, 400f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset(1000f, 500f),
                previousPressed = true,
                historical = listOf(HistoricalChange(10L, Offset(990f, 495f))),
            )
        )
        reference.addPosition(10L, Offset(990f, 495f))
        reference.addPosition(20L, Offset(800f, 400f))

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        val expected = reference.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isLessThan(0f)
        assertThat(velocity.y).isLessThan(0f)
        assertThat(velocity.x).isWithin(0.1f).of(expected.x)
        assertThat(velocity.y).isWithin(0.1f).of(expected.y)
    }

    @Test
    fun addIndirectPointerInputChange_upAfter40msGap_resetsTracking() {
        val tracker = FrameworkVelocityTracker()

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 0L,
                position = Offset(1000f, 0f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset(1000f, 0f),
                previousPressed = false,
            )
        )
        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 10L,
                position = Offset(900f, 0f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset(1000f, 0f),
                previousPressed = true,
            )
        )
        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 20L,
                position = Offset(800f, 0f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 10L,
                previousPosition = Offset(900f, 0f),
                previousPressed = true,
            )
        )
        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 70L,
                position = Offset(800f, 0f),
                pressed = false,
                pressure = 0.0f,
                previousUptimeMillis = 20L,
                previousPosition = Offset(800f, 0f),
                previousPressed = true,
            )
        )

        assertThat(tracker.calculateVelocity(MaximumVelocity)).isEqualTo(Velocity.Zero)
    }

    @Test
    fun addIndirectPointerInputChange_upWithin40msGap_ignoresUpPosition() {
        val tracker = FrameworkVelocityTracker()
        val reference = FrameworkVelocityTracker()

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 0L,
                position = Offset(1000f, 0f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset(1000f, 0f),
                previousPressed = false,
            )
        )
        reference.addPosition(0L, Offset(1000f, 0f))

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 10L,
                position = Offset(900f, 0f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 0L,
                previousPosition = Offset(1000f, 0f),
                previousPressed = true,
            )
        )
        reference.addPosition(10L, Offset(900f, 0f))

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 20L,
                position = Offset(800f, 0f),
                pressed = true,
                pressure = 1.0f,
                previousUptimeMillis = 10L,
                previousPosition = Offset(900f, 0f),
                previousPressed = true,
            )
        )
        reference.addPosition(20L, Offset(800f, 0f))

        tracker.addIndirectPointerInputChange(
            IndirectPointerInputChange(
                id = PointerId(0L),
                uptimeMillis = 30L,
                position = Offset(5000f, 5000f),
                pressed = false,
                pressure = 0.0f,
                previousUptimeMillis = 20L,
                previousPosition = Offset(800f, 0f),
                previousPressed = true,
            )
        )

        val velocity = tracker.calculateVelocity(MaximumVelocity)
        val expected = reference.calculateVelocity(MaximumVelocity)
        assertThat(velocity.x).isLessThan(0f)
        assertThat(velocity.x).isWithin(0.1f).of(expected.x)
        assertThat(velocity.y).isWithin(0.1f).of(expected.y)
    }
}

private fun createDownEvent(timeMillis: Long, position: Offset) =
    PointerInputChange(
        id = PointerId(0),
        uptimeMillis = timeMillis,
        position = position,
        pressed = true,
        pressure = 1.0f,
        previousUptimeMillis = 0,
        previousPosition = Offset.Zero,
        previousPressed = false,
        isInitiallyConsumed = false,
        type = PointerType.Touch,
        historical = emptyList(),
        scrollDelta = Offset.Zero,
        scaleFactor = 1.0f,
        panOffset = Offset.Zero,
        originalEventPosition = position,
    )

private fun createMoveEvent(
    timeMillis: Long,
    position: Offset,
    history: List<HistoricalChange> = emptyList(),
) =
    PointerInputChange(
        id = PointerId(0),
        uptimeMillis = timeMillis,
        position = position,
        pressed = true,
        pressure = 1.0f,
        previousUptimeMillis = 0,
        previousPosition = Offset.Zero,
        previousPressed = true,
        isInitiallyConsumed = false,
        type = PointerType.Touch,
        historical = history,
        scrollDelta = Offset.Zero,
        scaleFactor = 1.0f,
        panOffset = Offset.Zero,
        originalEventPosition = position,
    )

private fun createUpEvent(timeMillis: Long) =
    PointerInputChange(
        id = PointerId(0),
        uptimeMillis = timeMillis,
        position = Offset.Zero,
        pressed = false,
        pressure = 1.0f,
        previousUptimeMillis = 0,
        previousPosition = Offset.Zero,
        previousPressed = true,
        isInitiallyConsumed = false,
    )
